package sm.domain.sys.development.billconversion.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.ResolvableType;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.http.MockHttpInputMessage;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionValidateForm;
import sm.domain.sys.development.billconversion.model.form.DrawOptionsForm;
import sm.domain.sys.development.billconversion.model.form.DrawSourcesForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.formula.contract.FormulaDefinition;
import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversionRequestConfigTests {
    private final JsonMapper defaults = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private final JacksonJsonHttpMessageConverter converter = new JacksonJsonHttpMessageConverter(defaults);

    @BeforeEach
    void configure() {
        var builder = HttpMessageConverters.forServer().registerDefaults().withJsonConverter(converter);
        new ConversionRequestConfig().configureMessageConverters(builder);
        builder.build();
    }

    @Test
    void standaloneFileDoesNotAcceptLocalIdentitiesOrRepeatedProperties() throws IOException {
        String content = """
                {"number":"createOrder","name":"生成工单","rule":{"schemaVersion":1}}
                """;
        assertEquals("createOrder", read(ConversionFileForm.class, content).number());
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionFileForm.class, content.replace("\"生成工单\"", "123")));
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionFileForm.class, content.replace(":1", ":\"1\"")));
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionFileForm.class, content.replace(":1", ":1,\"allowRepeat\":2")));
        for (String extra : List.of("id", "version", "workspaceGroupId", "sourceSnapshot", "probes", "number")) {
            String unexpected = "{\"" + extra + "\":null," + content.substring(1);
            assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionFileForm.class, unexpected));
        }
    }

    @Test
    void unknownAndDuplicatePropertiesAndTrailingPayloadsAreRejected() {
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionSaveForm.class, "{\"rule\":{\"schemaVersion\":1,\"probes\":[]}}"));
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionPublishForm.class, "{\"id\":\"5\",\"version\":1,\"probes\":[]}"));
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionPublishForm.class, "{\"id\":\"5\",\"version\":1,\"version\":2}"));
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionPublishForm.class, "{\"id\":\"5\",\"version\":1.5}"));
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionPublishForm.class, "{\"id\":\"5\",\"version\":1} {}"));
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionSimulationForm.class, """
            {"expectedOrgId":"6","businessDate":"2024-02-29","sourceId":"7","sourceVersion":0,"source":{"values":{}}}
            """));
    }

    @Test
    void drawCannotOverrideTheSourceObjectOrDefinitionVersion() throws IOException {
        String options = """
                {"targetKey":"sys.base.target","expectedOrgId":"6"}
                """;
        assertEquals(6L, read(DrawOptionsForm.class, options).expectedOrgId());
        assertThrows(HttpMessageNotReadableException.class, () -> read(DrawOptionsForm.class, options.replace("}", ",\"sourceKey\":\"sys.base.other\"}")));
        String sources = """
                {"targetKey":"sys.base.target","expectedOrgId":"6","ruleId":"9223372036854775807","publishedVersion":2,"pageNum":1,"pageSize":20}
                """;
        assertEquals(Long.MAX_VALUE, read(DrawSourcesForm.class, sources).getRuleId());
        for (String extra : new String[]{"sourceKey", "sourceVersion", "draft", "allowRepeat"}) {
            String forged = sources.replace("}", ",\"" + extra + "\":null}");
            assertThrows(HttpMessageNotReadableException.class, () -> read(DrawSourcesForm.class, forged));
        }
    }

    @Test
    void pushOnlyAcceptsTheSourceIdentityAndPublishedRule() throws IOException {
        String command = """
                {"objectKey":"sys.base.source","id":"9223372036854775807","expectedOrgId":"6","version":0,
                 "businessDate":"2024-02-29","ruleId":"9223372036854775806","publishedVersion":2,
                 "requestId":"436e71d6-a15e-4e38-8238-3bbae32d82a8"}
                """;
        assertEquals(Long.MAX_VALUE, read(PushExecuteForm.class, command).id());
        for (String extra : new String[]{"rule", "draft", "targetId", "allowRepeat", "writebacks", "rowSources"}) {
            String forged = command.replace("}", ",\"" + extra + "\":null}");
            assertThrows(HttpMessageNotReadableException.class, () -> read(PushExecuteForm.class, forged));
        }
    }

    @Test
    void acceptsCompleteFormulaSnapshotsInsideBranchConditions() throws IOException {
        var params = List.of(new Parameter("amount", "金额", "DECIMAL"));
        var formula = new FormulaDefinition("custom.amount.v1", "金额", null, params, "DECIMAL", "amount", List.of());
        for (int revision = 2; revision <= 8; revision++) {
            formula = new FormulaDefinition("custom.amount.v" + revision, "金额", null, params, "DECIMAL", formula.key() + "(amount)", List.of(formula));
        }
        String payload = """
                {"rule":{"schemaVersion":1,"mappings":[{"value":{"kind":"CONDITION","branches":[{"condition":{"logic":"ALL","conditions":[
                  {"operator":"GT","left":{"kind":"FUNCTION","key":"custom.amount.v8","formula":%s,
                  "arguments":[{"kind":"LITERAL","literal":"1"}]},"right":"0"}]}}]}}]}}
                """.formatted(defaults.writeValueAsString(formula));
        var saved = read(ConversionSaveForm.class, payload);
        assertEquals(formula, saved.rule().mappings().getFirst().value().branches().getFirst().condition().conditions().getFirst().left().formula());
    }

    @Test
    void deeplyRecursiveExpressionsAreRejectedBeforeConstructingTheRule() {
        String nested = "{\"kind\":\"CONDITION\",\"otherwise\":".repeat(200) + "{\"kind\":\"NULL\"}" + "}".repeat(200);
        String request = "{\"rule\":{\"schemaVersion\":1,\"bizDate\":" + nested + "}}";
        assertThrows(HttpMessageNotReadableException.class, () -> read(ConversionValidateForm.class, request));
    }

    @Test
    void validSimulationPreservesDatesAndLargeIdsWithoutChangingOtherModules() throws IOException {
        var form = read(ConversionSimulationForm.class, """
            {"expectedOrgId":"6","businessDate":"2024-02-29","sourceId":"9223372036854775807","sourceVersion":0,
             "probes":[{"name":"文字","type":"TEXT","value":{"kind":"LITERAL","literal":"试算"}}],
             "rule":{"schemaVersion":1,"mappings":[{"target":{"scope":"head","fieldId":"name"},"onNull":"ERROR",
                "value":{"kind":"CONDITION","branches":[{"condition":{"logic":"ALL","conditions":[
                  {"operator":"EQ","left":{"kind":"FUNCTION","key":"concat.v1","arguments":[{"kind":"HEADER","key":"number"},{"kind":"LITERAL","literal":"后缀"}]},"right":"文字"}]},
                  "value":{"kind":"HEADER","key":"number"}}],"otherwise":{"kind":"LITERAL","literal":"其他"}}}]}}
            """);
        assertEquals(Long.MAX_VALUE, form.sourceId());
        assertEquals(LocalDate.of(2024, 2, 29), form.businessDate());
        assertEquals("试算", form.probes().getFirst().value().literal());
        assertSame(defaults, converter.getMapper());
        assertFalse(defaults.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));
        assertTrue(converter.getMappersForType(OtherRequest.class).isEmpty());
        assertEquals("保留", read(OtherRequest.class, "{\"name\":\"保留\",\"extra\":1}").name());
    }

    private <T> T read(Class<T> type, String body) throws IOException {
        var input = new MockHttpInputMessage(body.getBytes(StandardCharsets.UTF_8));
        input.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return type.cast(converter.read(ResolvableType.forClass(type), input, null));
    }

    private record OtherRequest(String name) {
    }
}
