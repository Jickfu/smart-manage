package sm.domain.sys.monitor.script.service;

import java.util.Map;

import jakarta.validation.Validation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.test.DemoService;
import sm.domain.test.ValidationDemoService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScriptExecutorTests {
    private ScriptExecutor executor;

    @AfterEach
    void shutdownExecutor() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    @Test
    void shouldInvokePublicDomainServiceWithStructuredArgument() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        when(applicationContext.getBean("demoService")).thenReturn(new DemoService());
        JsonMapper jsonMapper = JsonMapper.builder().build();
        executor = executor(applicationContext, jsonMapper);

        ScriptExecutionOutcome outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 5, 10000),
                "const service = app.getService('demoService');\n"
                        + "return service.echo({ name: 'Smart Manage' });");

        assertThat(outcome.status()).as(outcome.errorMessage()).isEqualTo("SUCCESS");
        assertThat(outcome.output()).contains("Smart Manage");
    }

    @Test
    void rejectsHiddenOverloadEvenWithNullRequest() {
        var context = mock(ApplicationContext.class);
        when(context.getBean("demoService")).thenReturn(new DemoService());
        executor = executor(context, JsonMapper.builder().build());

        var outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 5, 10000),
                "return app.getService('demoService').echo({ name: 'valid' }, null);");

        assertThat(outcome.status()).isEqualTo("ERROR");
        assertThat(outcome.errorMessage()).contains("没有匹配的服务方法：DemoService.echo");
    }

    @Test
    void generatedCollectionExampleUsesTypedMembersAndCanBeExecuted() {
        var context = mock(ApplicationContext.class);
        var demo = new DemoService();
        when(context.getBean("demoService")).thenReturn(demo);
        when(context.getBeansWithAnnotation(org.springframework.stereotype.Service.class))
                .thenReturn(Map.of("demoService", demo));
        var mapper = JsonMapper.builder().build();
        executor = executor(context, mapper);
        var method = new ScriptServiceCatalog(context, mapper).metadata().getFirst().getMethods().getFirst();

        assertThat(method.getParameters().getFirst().getFields()).extracting("name").containsExactly("name");
        var outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 5, 10000), method.getExample());

        assertThat(outcome.status()).as(outcome.errorMessage()).isEqualTo("SUCCESS");
        assertThat(outcome.output()).contains("示例值-1");
    }

    @Test
    void convertsCollectionMembersToDeclaredFormType() {
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean("validationDemoService")).thenReturn(new ValidationDemoService());
        executor = executor(context, JsonMapper.builder().build());

        ScriptExecutionOutcome outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 5, 10000), """
                return app.getService('validationDemoService').validateBatch([
                    { id: 1, name: 'valid', quantity: 1, nested: { code: 'N' } }
                ]);
                """);

        assertThat(outcome.status()).as(outcome.errorMessage()).isEqualTo("SUCCESS");
        assertThat(outcome.output()).isEqualTo("valid");
    }

    @Test
    void shouldRejectNonServiceBean() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        when(applicationContext.getBean("unsafeBean")).thenReturn(new UnsafeBean());
        JsonMapper jsonMapper = JsonMapper.builder().build();
        executor = executor(applicationContext, jsonMapper);

        ScriptExecutionOutcome outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 5, 10000),
                "return app.getService('unsafeBean');");

        assertThat(outcome.status()).isEqualTo("ERROR");
        assertThat(outcome.errorMessage()).contains("不允许访问该 Bean");
    }

    @Test
    void shouldCancelInfiniteLoopAtDeadline() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        JsonMapper jsonMapper = JsonMapper.builder().build();
        executor = executor(applicationContext, jsonMapper);

        ScriptExecutionOutcome outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 1, 10000),
                "while (true) {};");

        assertThat(outcome.status()).isEqualTo("TIMEOUT");
        assertThat(outcome.executeDuration()).isGreaterThanOrEqualTo(900);
    }

    @Test
    void shouldTruncateExcessiveOutput() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        JsonMapper jsonMapper = JsonMapper.builder().build();
        executor = executor(applicationContext, jsonMapper);

        ScriptExecutionOutcome outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 5, 1000),
                "console.log('x'.repeat(5000));");

        assertThat(outcome.status()).isEqualTo("SUCCESS");
        assertThat(outcome.truncated()).isTrue();
        assertThat(outcome.output()).hasSizeLessThanOrEqualTo(1000);
    }

    @Test
    void outputLimitCountsWholeUnicodeCodePoints() {
        executor = executor(mock(ApplicationContext.class), JsonMapper.builder().build());
        var config = new ScriptExecutionConfig("ATOMIC", 5, 1000);
        var controlOutput = executor.execute(config, "return '\\x00中文\\x00'");
        assertThat(controlOutput.output()).isEqualTo("\0中文\0");
        var shortOutput = executor.execute(config, "return '字'.repeat(400)");
        assertThat(shortOutput.truncated()).isFalse();
        assertThat(shortOutput.output()).isEqualTo("字".repeat(400));
        var longOutput = executor.execute(config, "return '字'.repeat(999) + '🌿后'");
        assertThat(longOutput.truncated()).isTrue();
        assertThat(longOutput.output()).isEqualTo("字".repeat(999) + "🌿");
    }

    @Test
    void timeoutDuringHighFrequencyOutputDoesNotRaceWithContextClose() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        JsonMapper jsonMapper = JsonMapper.builder().build();
        executor = executor(applicationContext, jsonMapper);

        ScriptExecutionOutcome outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 1, 4096),
                "while (true) { console.log('0123456789'.repeat(100)); }");

        assertThat(outcome.status()).isEqualTo("TIMEOUT");
        assertThat(outcome.output()).hasSizeLessThanOrEqualTo(4096);
    }

    public static class UnsafeBean {
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            validate | { name: 'valid', quantity: 1, nested: { code: 'N' } } | ID不能为空
            validate | null | 表单不能为空
            validate | { id: 1, name: ' ', quantity: 1, nested: { code: 'N' } } | 名称不能为空
            validate | { id: 1, name: '123456789', quantity: 1, nested: { code: 'N' } } | 名称不能超过8个字符
            validate | { id: 1, name: 'valid', quantity: 11, nested: { code: 'N' } } | 数量不能大于10
            validate | { id: 1, name: 'valid', quantity: 1, nested: { code: ' ' } } | 嵌套编码不能为空
            validateBatch | [null] | 成员不能为空
            validateBatch | [{ id: 1, name: 'valid', nested: { code: 'N' } }, { name: 'bad' }] | ID不能为空
            """)
    void rejectsInvalidArgumentsBeforeInvokingService(String method, String argument, String expectedMessage) {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        ValidationDemoService demoService = new ValidationDemoService();
        when(applicationContext.getBean("validationDemoService")).thenReturn(demoService);
        JsonMapper jsonMapper = JsonMapper.builder().build();
        executor = executor(applicationContext, jsonMapper);

        ScriptExecutionOutcome outcome = executor.execute(new ScriptExecutionConfig("ATOMIC", 5, 10000),
                "return app.getService('validationDemoService')." + method + "(" + argument + ");");

        assertThat(outcome.status()).isEqualTo("ERROR");
        assertThat(outcome.errorMessage()).contains(expectedMessage);
        assertThat(demoService.invocationCount()).isZero();
    }

    private ScriptExecutor executor(ApplicationContext applicationContext, JsonMapper jsonMapper) {
        ScriptServiceCatalog catalog = new ScriptServiceCatalog(applicationContext, jsonMapper);
        return new ScriptExecutor(new ScriptServiceGateway(catalog, jsonMapper,
                Validation.buildDefaultValidatorFactory().getValidator()), jsonMapper);
    }
}
