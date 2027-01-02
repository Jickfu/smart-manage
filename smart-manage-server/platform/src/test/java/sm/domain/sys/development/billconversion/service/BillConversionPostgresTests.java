package sm.domain.sys.development.billconversion.service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.ConversionIdForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPageForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.form.ConversionValidateForm;
import sm.domain.sys.development.billconversion.model.form.DrawOptionsForm;
import sm.domain.sys.development.billconversion.model.form.DrawSourcesForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushOptionsForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;
import sm.domain.sys.development.billconversion.model.vo.DrawOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushReceiptVO;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.contract.BillDefinition;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillField;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.CodeBillPreparation;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillFieldAccessService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 经真实发布表、转换规则版本、目标引用与事务代理核对试算边界。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillConversionPostgresTests extends BillConversionFixture {
    private static final String SOURCE = "sys.base.convertfrom";
    private static final String TARGET = "sys.base.convertto";
    private static final String MODEL = """
            {"objectKey":"sys.base.convertfrom","name":"费用申请","operations":["save"],"plugins":[],"listFields":["item"],
             "entities":[{"id":"header","key":"head","name":"基本信息","tableName":"t_sys_convertfrom","fields":[
               {"id":"item","key":"kind","name":"费用项目","type":"BASIC","column":"kind","category":"VERIFY_CONVERSION"},
               {"id":"note","key":"note","name":"备注","type":"TEXT","column":"note"},
               {"id":"date","key":"day","name":"日期","type":"DATE","column":"day","rules":{"defaultSource":"BIZ_DATE"}},
               {"id":"total","key":"total","name":"合计","type":"INTEGER","column":"total","rules":{"sumFieldId":"quantity"}}]},
               {"id":"detail","key":"lines","name":"明细","tableName":"t_sys_convertfrom_line","fields":[
               {"id":"quantity","key":"amount","name":"数量","type":"INTEGER","column":"amount","required":true}]}],
             "layout":{"id":"root","type":"Flex","children":[
               {"id":"fields","type":"FieldPanel","children":[
                {"id":"itemInput","type":"Field","fieldId":"item"},{"id":"noteInput","type":"Field","fieldId":"note"},
                {"id":"dayInput","type":"Field","fieldId":"date"},{"id":"totalInput","type":"Field","fieldId":"total"}]},
               {"id":"table","type":"EntryTable","entityId":"detail","children":[
                {"id":"amountInput","type":"Field","fieldId":"quantity"}]}]}}
            """;
    private static final String TARGET_MODEL = MODEL.replace("convertfrom", "convertto").replace("费用申请", "费用报销")
            .replace("[\"save\"]", "[\"save\",\"submit\",\"delete\"]");
    private static final String RULE = """
            {"schemaVersion":1,"source":{"objectKey":"sys.base.convertfrom","version":1},"target":{"objectKey":"sys.base.convertto","version":1},
             "bizDate":{"kind":"PARAMETER","key":"businessDate"},"plugins":[],
             "entries":[{"targetEntryId":"detail","sourceEntryId":"detail","mode":"EACH"}],
             "mappings":[
              {"target":{"scope":"head","fieldId":"item"},"onNull":"ERROR","value":{"kind":"LITERAL","literal":"98703"}},
              {"target":{"scope":"head","fieldId":"note"},"onNull":"ERROR","value":{"kind":"FIELD","scope":"head","fieldId":"item","propertyId":"name"}},
              {"target":{"scope":"detail","fieldId":"quantity"},"onNull":"ERROR","value":{"kind":"FIELD","scope":"detail","fieldId":"quantity"}}]}
            """;

    private int callbacks;
    private BillConversionService rules;
    private BillObjectGateway gateway;
    private String deniedSave;

    @Override
    protected DataScope dataScope(long userId, long orgId, String resource, String action) {
        return resource.equals(deniedSave) && "SAVE".equals(action)
                ? new DataScope(false, false, Set.of(), userId)
                : super.dataScope(userId, orgId, resource, action);
    }

    @Override
    protected void registerProviders() {
        context.registerBean(ConversionPlugin.AfterLink.class, () -> new ConversionPlugin.AfterLink() {
            @Override
            public Definition definition() {
                return new Definition("verify.linked.v1", "核对入账", Stage.AFTER_LINK, Map.of("note", "TEXT"), Set.of(), false);
            }

            @Override
            public void linked(Receipt receipt, Map<String, Object> arguments) {
                assertThat(arguments).containsEntry("note", "交通费");
                assertThat(receipt.links()).hasSize(2).allMatch(link -> link.sourceRowId() > 0 && link.targetRowId() > 0);
                assertThat(receipt.contributions()).hasSize(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push_row", Integer.class)).isEqualTo(2);
                callbacks++;
                if (callbacks == 1) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "核对入账失败");
                }
            }
        });
        context.registerBean(CodeBillPreparation.class, () -> {
            var provider = mock(CodeBillPreparation.class);
            doReturn(Organization.class).when(provider).type();
            return provider;
        });
    }

    @BeforeEach
    void services() {
        rules = context.getBean(BillConversionService.class);
        gateway = context.getBean(BillObjectGateway.class);
    }

    @Test
    void savesPublishesAndPreparesAuthorizedReferencesAndRowsWithoutWritingTheTarget() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var source = createSource();
            var rule = json.readValue(RULE, ConversionRuleForm.class);
            assertThat(rules.validate(new ConversionValidateForm(rule))).isEmpty();
            var saved = rules.save(new ConversionSaveForm(null, null, "expense_verify", "生成费用单", rule));
            assertThat(saved.changed()).isTrue();
            assertThat(saved.name()).isEqualTo("生成费用单");
            assertThat(saved.version()).isZero();
            assertThat(saved.sourceSnapshot().objectKey()).isEqualTo(SOURCE);
            assertThat(saved.targetSnapshot().objectKey()).isEqualTo(TARGET);
            assertThat(rules.detail(new ConversionIdForm(saved.id()))).isEqualTo(saved);
            var release = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
            assertThat(release.publishedVersion()).isEqualTo(1);
            assertThat(release.changed()).isFalse();
            assertThat(rules.publish(new ConversionPublishForm(release.id(), release.version()))).isEqualTo(release);
            var page = rules.listPage(new ConversionPageForm(1, 10, "expense_verify", SOURCE, TARGET, "sys", "base"));
            assertThat(page.records()).singleElement().satisfies(row -> {
                assertThat(row).usingRecursiveComparison().ignoringFields("rule", "sourceSnapshot", "targetSnapshot").isEqualTo(release);
                assertThat(row.rule()).isNull();
                assertThat(row.sourceSnapshot()).isNull();
                assertThat(row.targetSnapshot()).isNull();
            });
            var available = rules.sourcePage(new ConversionSourceForm(SOURCE, 1, 1L, 1, 10, null));
            assertThat(available.records()).singleElement().satisfies(row -> assertThat(row.id()).isEqualTo(source));
            var constants = rules.constantPage(new ConversionConstantForm(TARGET, 1, 1L, "head", "item", 1, 10, "补贴", null));
            assertThat(constants.records()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(98703L));

            var date = LocalDate.of(2030, 4, 2);
            var request = new ConversionSimulationForm(release.rule(), List.of(), source, 0, 1L, date);
            var result = rules.simulate(request);
            assertThat(result.issues()).isEmpty();
            assertThat(result.status()).isEqualTo("PASSED");
            assertThat(result.head().values()).containsExactlyInAnyOrderEntriesOf(Map.of("note", "交通费", "kind", "98703", "day", date.toString(), "total", "5"));
            assertThat(result.head().references().get("kind").getFirst().name()).isEqualTo("补贴");
            assertThat(result.entries().get("lines")).extracting(row -> row.values().get("amount")).containsExactly("2", "3");
            var original = gateway.read(SOURCE, 1, source);
            assertThat(result.traces().stream().filter(trace -> "quantity".equals(trace.fieldId())).flatMap(trace -> trace.sourceRowIds().stream()).toList())
                    .containsExactlyElementsOf(original.entries().get("lines").stream().map(row -> row.id()).toList());
            assertThat(original.header().version()).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto_line", Long.class)).isZero();
            assertThat(rules.detail(new ConversionIdForm(release.id()))).isEqualTo(release);
            assertThat(jdbc.queryForObject("SELECT definition FROM t_sys_bill_conversion_release WHERE rule_id=?", String.class, release.id()))
                    .doesNotContain("交通费", "补贴", Long.toString(source));

            jdbc.update("UPDATE t_sys_basic_data_item SET enabled=false WHERE id=98703");
            var invalid = rules.simulate(request);
            assertThat(invalid.status()).isEqualTo("FAILED");
            assertThat(invalid.issues()).anyMatch(issue -> "item".equals(issue.fieldId()));
            assertThat(invalid.head()).isNull();
            assertThat(invalid.traces()).isEmpty();
            assertThat(invalid.entries()).isEmpty();
        });
    }

    @Test
    void savesAnIncompleteDraftAndExecutesOnlyDeclaredConversionPlugins() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = createSource();
            var incomplete = json.readValue(RULE
                    .replace("\"kind\":\"PARAMETER\",\"key\":\"businessDate\"", "\"kind\":\"FIELD\""), ConversionRuleForm.class);
            var draft = rules.save(new ConversionSaveForm(null, null, "draft_conversion", "编辑中", incomplete));
            assertThat(rules.validate(new ConversionValidateForm(incomplete))).isNotEmpty();
            assertThrows(BizException.class, () -> rules.publish(new ConversionPublishForm(draft.id(), draft.version())));
            assertThat(rules.detail(new ConversionIdForm(draft.id())).publishedVersion()).isZero();

            var configured = RULE.replace("\"plugins\":[]", """
                    "plugins":[{"key":"conversion.requireText.v1","enabled":false,"bindings":{"text":"note"}},
                    {"key":"conversion.trimText.v1","enabled":true,"bindings":{"text":"note"}}]
                    """).replace("\"kind\":\"FIELD\",\"scope\":\"head\",\"fieldId\":\"item\",\"propertyId\":\"name\"", "\"kind\":\"LITERAL\",\"literal\":\"  行程  \"");
            var rule = json.readValue(configured, ConversionRuleForm.class);
            var date = LocalDate.of(2030, 4, 2);
            var result = rules.simulate(new ConversionSimulationForm(rule, List.of(), source, 0, 1L, date));
            assertThat(result.status()).isEqualTo("PASSED");
            assertThat(result.head().values()).containsEntry("note", "行程");
            assertThat(result.traces()).anyMatch(trace -> "去除目标文本首尾空格".equals(trace.description()));
            var guarded = json.readValue(configured.replace("\"enabled\":false", "\"enabled\":true"), ConversionRuleForm.class);
            var blocked = rules.simulate(new ConversionSimulationForm(guarded, List.of(), source, 0, 1L, date));
            assertThat(blocked.status()).isEqualTo("FAILED");
            assertThat(blocked.issues()).anyMatch(issue -> "conversion.requireText.v1".equals(issue.fieldId()));
            // 条件未命中时不执行上面的转换前插件，也不试图准备目标单据。
            var excluded = json.readValue(configured.replace("\"enabled\":false", "\"enabled\":true").replace("\"plugins\":", """
                    "condition":{"logic":"ALL","conditions":[{"left":{"kind":"HEADER","key":"number"},"operator":"EQ","right":"OTHER"}]},
                    "plugins":
                    """), ConversionRuleForm.class);
            var skipped = rules.simulate(new ConversionSimulationForm(excluded, List.of(), source, 0, 1L, date));
            assertThat(skipped.status()).isEqualTo("NOT_APPLICABLE");
            assertThat(skipped.head()).isNull();
            assertThat(skipped.traces()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Long.class)).isZero();
        });
    }

    @Test
    void targetPreparationRechecksSourceReferencesEvenIfTheSourceVersionDidNotChange() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = createSource();
            var rule = json.readValue(RULE, ConversionRuleForm.class);
            var request = new ConversionSimulationForm(rule, List.of(), source, 0, 1L, LocalDate.of(2030, 4, 2));
            var transactions = context.getBean(BillConversionTxService.class);
            var snapshot = transactions.load(request);
            jdbc.update("UPDATE t_sys_basic_data_item SET name='差旅费' WHERE id=98702");
            var failure = assertThrows(BizException.class, () -> transactions.prepare(request, snapshot, null));
            assertThat(failure.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Long.class)).isZero();
        });
    }

    @Test
    void simulationDiscardsAPluginDiagnosticWhenTheSourceChanged() {
        var rule = json.readValue("""
                {"schemaVersion":1,"source":{"objectKey":"sys.base.org","version":1},"target":{"objectKey":"sys.base.org","version":1},
                 "bizDate":{"kind":"HEADER","key":"bizDate"},"entries":[],"mappings":[],
                 "plugins":[{"key":"conversion.requireText.v1","enabled":true,"bindings":{"text":"name"}}]}
                """, ConversionRuleForm.class);
        var date = LocalDate.of(2030, 4, 2);
        var provider = context.getBean(CodeBillPreparation.class);
        var header = new BillPage.Item(991L, 0, "FROM-991", date, "A");
        when(provider.read(991L)).thenReturn(
                new BillDocument(header, new BillDocument.Data(Map.of("name", ""), Map.of()), Map.of()),
                new BillDocument(header, new BillDocument.Data(Map.of("name", "更新后的名称"), Map.of()), Map.of()));
        var request = new ConversionSimulationForm(rule, List.of(), 991L, 0, 1L, date);
        var failure = assertThrows(BizException.class, () -> rules.simulate(request));
        assertThat(failure.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode());
    }

    @Test
    void pushRechecksTheReferenceProjectionAfterCalculationBeforeCreatingADraft() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var request = publishPush(source, false);
            var tx = context.getBean(BillPushTxService.class);
            var input = tx.load(request);
            var calculated = input.plan().calculate(input.source(), 1L, request.businessDate());
            jdbc.update("UPDATE t_sys_basic_data_item SET name='核算项目变更' WHERE id=98702");
            var failure = assertThrows(BizException.class, () -> tx.persist(request, input, calculated.draft(), calculated.rowSources()));
            assertThat(failure.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push", Long.class)).isZero();
            assertThat(gateway.read(SOURCE, 1, source).header().version()).isZero();
        });
    }

    private long sourceForPush() {
        return createSource(writebackModel());
    }

    private static String writebackModel() {
        return MODEL.replace("[\"save\"]", "[\"save\",\"delete\",\"submit\"]")
                .replace("{\"id\":\"total\",", """
                  {"id":"received","key":"received","name":"累计报销","type":"INTEGER","column":"received","rules":{"readOnly":true,"defaultValue":"0","max":"20"}},
                  {"id":"total",
                  """).replace("{\"id\":\"dayInput\"", """
                  {"id":"receivedInput","type":"Field","fieldId":"received"},{"id":"dayInput"
                  """);
    }

    private PushExecuteForm publishPush(long source, boolean repeat) {
        var rule = json.readValue(RULE.replace("\"plugins\":[]", """
            "plugins":[],"allowRepeat":%s,"writebacks":[{"sourceFieldId":"received","targetFieldId":"total"}]
            """.formatted(repeat)), ConversionRuleForm.class);
        var saved = rules.save(new ConversionSaveForm(null, null, "expense_push", "按预计费用生成", rule));
        var released = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
        return new PushExecuteForm(SOURCE, source, 1L, 0, LocalDate.of(2030, 4, 2), released.id(), released.publishedVersion(), UUID.randomUUID().toString());
    }

    private BillSaveForm changeAmount(String key, long id, String amount, boolean dropFirst) {
        var current = gateway.read(key, 1, id);
        var rows = current.entries().get("lines");
        var second = new BillSaveForm.Row(rows.getLast().id(), Map.of("amount", amount));
        var first = new BillSaveForm.Row(rows.getFirst().id(), rows.getFirst().data().values());
        return new BillSaveForm(key, 1, 1L, id, current.header().version(), current.header().bizDate(), current.head().values(),
                Map.of("lines", dropFirst ? List.of(second) : List.of(second, first)));
    }

    @Test
    void drawsPublishedRulesAndAuthorizedHeadersThenReusesTheOriginalPushChecks() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var request = publishPush(source, false);
            var push = context.getBean(BillPushService.class);
            var options = new DrawOptionsForm(TARGET, 1L);
            var chosen = drawSources(request);
            var previous = rules.detail(new ConversionIdForm(request.ruleId()));
            var changed = rules.save(new ConversionSaveForm(previous.id(), previous.version(), previous.number(), "未发布的新名称", previous.rule()));
            rules.save(new ConversionSaveForm(null, null, "only_draft", "未发布的规则", previous.rule()));
            assertThat(push.drawOptions(options)).containsExactly(new DrawOptionVO(request.ruleId(), 1, "按预计费用生成", "expense_push", SOURCE, "费用申请"));
            assertThat(push.drawOptions(new DrawOptionsForm(SOURCE, 1L))).isEmpty();

            var draft = new BillDraft(1L, request.businessDate(), Map.of("kind", "98702"), Map.of("lines", List.of(Map.of("amount", "1"))));
            long other = gateway.createDraft(SOURCE, 1, draft);
            long hidden = gateway.createDraft(SOURCE, 1, draft);
            jdbc.update("UPDATE t_sys_convertfrom SET create_user=2 WHERE id=?", hidden);
            var header = gateway.read(SOURCE, 1, source).header();
            chosen.setPageSize(1);
            var page = push.drawSources(chosen);
            assertThat(page.getTotal()).isEqualTo(2);
            assertThat(page.getRecords()).extracting(BillPage.Item::id).containsExactly(other);
            chosen.setPageNum(2);
            assertThat(push.drawSources(chosen).getRecords()).containsExactly(header);
            chosen.setPageNum(1);
            chosen.setNumber(header.number());
            assertThat(push.drawSources(chosen).getRecords()).containsExactly(header);
            chosen.setNumber(header.number() + "%");
            assertThat(push.drawSources(chosen).getTotal()).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Long.class)).isZero();

            // 分页只提供单头候选。选中后的实际可用性始终以同一条下推链路为准。
            push.execute(request);
            chosen.setNumber(header.number());
            var refreshed = push.drawSources(chosen).getRecords().getFirst();
            assertThat(refreshed.version()).isEqualTo(1);
            assertThat(push.options(new PushOptionsForm(SOURCE, source, 1L, refreshed.version(), request.businessDate()))).isEmpty();
            rules.publish(new ConversionPublishForm(changed.id(), changed.version()));
            assertThrows(BizException.class, () -> push.drawSources(chosen));
            assertThat(push.drawOptions(options)).singleElement().satisfies(route -> assertThat(route.publishedVersion()).isEqualTo(2));
        });
    }

    private static DrawSourcesForm drawSources(PushExecuteForm request) {
        var form = new DrawSourcesForm();
        form.setTargetKey(TARGET);
        form.setExpectedOrgId(request.expectedOrgId());
        form.setRuleId(request.ruleId());
        form.setPublishedVersion(request.publishedVersion());
        return form;
    }

    @Test
    void drawRechecksTheTargetSourceAndOrganizationBeforeReturningAnySummary() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var policy = "\"dataPolicy\":{\"actions\":[\"read\",\"save\"]},\"plugins\":[]";
            long source = createSource(writebackModel().replace("\"plugins\":[]", policy), TARGET_MODEL.replace("\"plugins\":[]", policy));
            var request = publishPush(source, true);
            var push = context.getBean(BillPushService.class);
            var options = new DrawOptionsForm(TARGET, 1L);
            var chosen = drawSources(request);
            chosen.setTargetKey(SOURCE);
            assertThrows(BizException.class, () -> push.drawSources(chosen));
            chosen.setTargetKey(TARGET);
            when(user.getOrgId()).thenReturn(2L);
            assertThrows(BizException.class, () -> push.drawOptions(options));
            assertThrows(BizException.class, () -> push.drawSources(chosen));
            chosen.setExpectedOrgId(2L);
            assertThat(push.drawSources(chosen).getTotal()).isZero();
            when(user.getOrgId()).thenReturn(1L);
            chosen.setExpectedOrgId(1L);

            when(user.isAdministrator()).thenReturn(false);
            var grants = List.of("sys:base:convertfrom:listPage", "sys:base:convertfrom:detail", "sys:base:convertfrom:save",
                    "sys:base:convertto:listPage", "sys:base:convertto:detail", "sys:base:convertto:save");
            grant(grants);
            assertThat(push.drawOptions(options)).hasSize(1);
            assertThat(push.drawSources(chosen).getTotal()).isEqualTo(1);
            grant(grants.stream().filter(permission -> !"sys:base:convertfrom:detail".equals(permission)).toList());
            assertThat(push.drawOptions(options)).isEmpty();
            assertThrows(BizException.class, () -> push.drawSources(chosen));
            for (String denied : List.of("sys:base:convertto:detail", "sys:base:convertto:save")) {
                grant(grants.stream().filter(permission -> !denied.equals(permission)).toList());
                assertThrows(BizException.class, () -> push.drawOptions(options));
                assertThrows(BizException.class, () -> push.drawSources(chosen));
            }
            grant(grants);
            deniedSave = TARGET;
            assertThrows(BizException.class, () -> push.drawOptions(options));
            assertThrows(BizException.class, () -> push.drawSources(chosen));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {SOURCE, TARGET})
    void drawFiltersInvalidRulesAndRejectsChangedDefinitionsOnEitherEnd(String key) {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var request = publishPush(sourceForPush(), false);
            var push = context.getBean(BillPushService.class);
            var options = new DrawOptionsForm(TARGET, 1L);
            var chosen = drawSources(request);
            var alternate = json.readValue(RULE.replace("98703", "98702"), ConversionRuleForm.class);
            // 本地合法的资料内码不能作为可移植规则文件传给另一个环境。
            var file = new ConversionFileForm("expense_other", "另一个费用项目", alternate);
            var rejected = assertThrows(BizException.class, () -> rules.validateFile(file));
            assertThat(rejected.getMsg()).contains("本地基础资料固定值");
            var saved = rules.save(new ConversionSaveForm(null, null, "expense_other", "另一个费用项目", alternate));
            var released = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
            assertThat(push.drawOptions(options)).hasSize(2);
            // 一条规则的资料常量失效不能暴露该规则，也不能阻塞同来源的其他有效规则。
            jdbc.update("UPDATE t_sys_basic_data_item SET enabled=false WHERE id=98703");
            assertThat(push.drawOptions(options)).extracting(DrawOptionVO::ruleId).containsExactly(released.id());
            assertThrows(BizException.class, () -> push.drawSources(chosen));
            chosen.setRuleId(released.id());
            assertThat(push.drawSources(chosen).getTotal()).isEqualTo(1);
            var designs = context.getBean(BillDesignService.class);
            var current = designs.detail(new BillDesignForm(key, null, null));
            String model = SOURCE.equals(key) ? writebackModel() : TARGET_MODEL;
            var updated = json.readValue(model.replace("费用", "新版费用"), BillDefinitionForm.class);
            var changed = designs.save(new BillDesignForm(key, current.version(), updated));
            try (var permissions = mockStatic(StpUtil.class)) {
                var blocked = assertThrows(BizException.class, () -> designs.publish(new BillDesignForm(key, changed.version(), null)));
                assertThat(blocked.getMsg()).contains("协同发布").doesNotContain("expense_other");
            }
            // 单发已阻止新版本错配。独立执行参与方的换版步骤，重现旧环境中遗留的错配规则，验证选单仍然拒绝读取。
            var delivery = context.getBean(BillDelivery.class);
            delivery.publishDraft(delivery.planDraft(key, Map.of()));
            assertThat(push.drawOptions(options)).isEmpty();
            assertThrows(BizException.class, () -> push.drawSources(chosen));
        });
    }

    @Test
    void crossOrganizationReadAllowsBothDirectionsButNeitherSimulationNorPush() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var policy = "\"dataPolicy\":{\"actions\":[\"read\"]},\"plugins\":[]";
            long source = createSource(MODEL.replace("\"plugins\":[]", policy), TARGET_MODEL.replace("\"plugins\":[]", policy));
            var rule = json.readValue(RULE, ConversionRuleForm.class);
            var saved = rules.save(new ConversionSaveForm(null, null, "expense_lookup", "跨组织联查", rule));
            var release = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
            var date = LocalDate.of(2030, 4, 2);
            var push = context.getBean(BillPushService.class);
            var receipt = push.execute(new PushExecuteForm(SOURCE, source, 1L, 0, date, release.id(), release.publishedVersion(), UUID.randomUUID().toString()));

            // 本人范围允许读取另一任职组织创建的两张单，联查必须定位其实际归属且不能提供编辑入口。
            when(user.getOrgId()).thenReturn(2L);
            var downstream = new PushRelationsForm(SOURCE, source, 2L);
            var upstream = new PushRelationsForm(TARGET, receipt.id(), 2L);
            assertThat(push.relations(downstream)).singleElement().satisfies(item -> {
                assertThat(item.id()).isEqualTo(receipt.id());
                assertThat(item.editable()).isFalse();
            });
            assertThat(push.relations(upstream)).singleElement().satisfies(item -> {
                assertThat(item.id()).isEqualTo(source);
                assertThat(item.editable()).isFalse();
            });
            assertThrows(BizException.class, () -> push.relations(new PushRelationsForm(SOURCE, source, 1L)));
            assertThat(rules.sourcePage(new ConversionSourceForm(SOURCE, 1, 2L, 1, 10, null)).total()).isZero();
            assertThrows(BizException.class, () -> rules.simulate(new ConversionSimulationForm(rule, List.of(), source, 0, 2L, date)));
            assertThrows(BizException.class, () -> push.options(new PushOptionsForm(SOURCE, source, 2L, 0, date)));
            assertThrows(BizException.class, () -> push.execute(new PushExecuteForm(SOURCE, source, 2L, 0, date, release.id(),
                    release.publishedVersion(), UUID.randomUUID().toString())));

            jdbc.update("UPDATE t_sys_convertto SET create_user = 2 WHERE id = ?", receipt.id());
            assertThat(push.relations(downstream)).isEmpty();
            assertThrows(BizException.class, () -> push.relations(upstream));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {SOURCE, TARGET})
    void rechecksSaveScopeForWritebackAndDraftBeforeOfferingExecutingOrReplaying(String denied) {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var policy = "\"dataPolicy\":{\"actions\":[\"read\",\"save\"]},\"plugins\":[]";
            long source = createSource(writebackModel().replace("\"plugins\":[]", policy), TARGET_MODEL.replace("\"plugins\":[]", policy));
            var request = publishPush(source, true);
            var push = context.getBean(BillPushService.class);
            var receipt = push.execute(request);
            var options = new PushOptionsForm(SOURCE, source, 1L, 1, request.businessDate());
            assertThat(push.options(options)).hasSize(1);
            assertThat(push.execute(request).editable()).isTrue();

            // 功能权限保持不变，单独收窄源单反写或目标草稿的保存范围，两个方向都仍可联查。
            deniedSave = denied;
            assertThat(push.options(options)).isEmpty();
            assertThrows(BizException.class, () -> push.execute(request));
            assertThrows(BizException.class, () -> push.execute(new PushExecuteForm(SOURCE, source, 1L, 1, request.businessDate(),
                    request.ruleId(), request.publishedVersion(), UUID.randomUUID().toString())));
            var relation = SOURCE.equals(denied) ? new PushRelationsForm(TARGET, receipt.id(), 1L) : new PushRelationsForm(SOURCE, source, 1L);
            assertThat(push.relations(relation)).singleElement().satisfies(item -> assertThat(item.editable()).isFalse());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Long.class)).isEqualTo(1L);
        });
    }

    @Test
    void partialPushValidatesAgainUnderLockAndReleasesOnlyDeletedRowsWithoutLosingReplay() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = createSource();
            var push = context.getBean(BillPushService.class);
            var runtime = context.getBean(BillRuntimeService.class);
            var command = quantityRequest(source);
            var nested = new TransactionTemplate(database.transaction.getTransactionManager());
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            var tx = context.getBean(BillPushTxService.class);
            var pending = tx.load(command);
            var calculation = pending.plan().calculate(pending.source(), 1L, command.businessDate(), pending.quantities());
            var other = new PushExecuteForm(SOURCE, source, 1L, 0, command.businessDate(), command.ruleId(), 1, UUID.randomUUID().toString(), command.quantities());
            long id = push.execute(other).id();
            // 第二个请求在第一个请求落库前已试算。源单版本不变也要在持锁后拒绝超量。
            assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> tx.persist(command, pending, calculation.draft(), calculation.rowSources())));
            var options = new PushOptionsForm(SOURCE, source, 1L, 0, command.businessDate());
            assertThat(push.options(options).getFirst().quantityEntries().getFirst().rows()).extracting(PushOptionVO.QuantityRow::remaining).containsExactly("0", "1");
            runtime.save(changeAmount(TARGET, id, "1", true));
            assertThat(push.options(options).getFirst().quantityEntries().getFirst().rows()).extracting(PushOptionVO.QuantityRow::remaining).containsExactly("2", "2");
            assertThat(push.execute(other).id()).isEqualTo(id);
            runtime.delete(new BillCommandForm(TARGET, 1, id, 1));
            assertThat(push.options(options).getFirst().quantityEntries().getFirst().rows()).extracting(PushOptionVO.QuantityRow::remaining).containsExactly("2", "3");
            assertThat(push.execute(command).id()).isNotEqualTo(id);
        });
    }

    private PushExecuteForm quantityRequest(long source) {
        var rule = json.readValue(RULE.replace("\"plugins\":[]", "\"plugins\":[],\"allowRepeat\":true")
                .replace("\"mode\":\"EACH\"", "\"mode\":\"EACH\",\"sourceQuantityFieldId\":\"quantity\",\"targetQuantityFieldId\":\"quantity\""), ConversionRuleForm.class);
        var saved = rules.save(new ConversionSaveForm(null, null, "parts_push", "分次生成", rule));
        var released = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
        var rows = gateway.read(SOURCE, 1, source).entries().get("lines");
        var selection = rows.stream().map(row -> new PushExecuteForm.Quantity("detail", row.id(), "2")).toList();
        return new PushExecuteForm(SOURCE, source, 1L, 0, LocalDate.of(2030, 4, 2), released.id(), 1, UUID.randomUUID().toString(), selection);
    }

    @ParameterizedTest
    @ValueSource(strings = {SOURCE, TARGET})
    void revokingEitherQuantityFieldHidesBalancesHistoryAndPreventsReplay(String hidden) {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = createSource();
            var command = quantityRequest(source);
            var push = context.getBean(BillPushService.class);
            push.execute(command);
            context.getBean(BillFieldAccessService.class).save(new BillFieldAccessForm(hidden, 1, 0,
                    List.of(new BillFieldAccessForm.Grant("quantity", List.of(), List.of()))));
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of("sys:base:convertfrom:listPage", "sys:base:convertfrom:detail", "sys:base:convertfrom:save",
                    "sys:base:convertto:listPage", "sys:base:convertto:detail", "sys:base:convertto:save"));
            assertThat(push.options(new PushOptionsForm(SOURCE, source, 1L, 0, command.businessDate()))).isEmpty();
            var links = push.relations(new PushRelationsForm(SOURCE, source, 1L));
            assertThat(links.getFirst().rows()).allMatch(row -> row.quantity() == null && row.originalQuantity() == null);
            assertThrows(BizException.class, () -> push.execute(command));
        });
    }

    @Test
    void appliesActualTotalsTracksRowsAndReversesOnlyTheDeletedTargetsContribution() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var request = publishPush(source, true);
            var runtime = context.getBean(BillRuntimeService.class);
            var push = context.getBean(BillPushService.class);
            var options = push.options(new PushOptionsForm(SOURCE, source, 1L, 0, request.businessDate()));
            assertThat(options).singleElement().satisfies(option -> assertThat(option.allowRepeat()).isTrue());
            var first = push.execute(request);
            assertThat(first.replayed()).isFalse();
            assertThat(push.execute(request).id()).isEqualTo(first.id());
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "5");
            var second = push.execute(new PushExecuteForm(SOURCE, source, 1L, 1, request.businessDate(), request.ruleId(), 1, UUID.randomUUID().toString()));
            assertThat(second.id()).isNotEqualTo(first.id());
            var upstream = new PushRelationsForm(TARGET, first.id(), 1L);
            var downstream = new PushRelationsForm(SOURCE, source, 1L);
            var links = push.relations(upstream).getFirst();
            assertThat(links.direction()).isEqualTo("UPSTREAM");
            assertThat(links.rows()).hasSize(2);
            var sourceRows = gateway.read(SOURCE, 1, source).entries().get("lines");
            var targetRows = gateway.read(TARGET, 1, first.id()).entries().get("lines");
            assertThat(links.rows()).anyMatch(row -> row.sourceRowId() == sourceRows.getFirst().id() && row.targetRowId() == targetRows.getFirst().id());
            assertThat(push.relations(downstream)).hasSize(2).allSatisfy(item -> {
                assertThat(item.editable()).isTrue();
                assertThat(item.rows()).hasSize(2);
            });

            // 先交换顺序并调整金额，再原样保存。后者不推进源单版本。
            runtime.save(changeAmount(TARGET, first.id(), "6", false));
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "13");
            assertThat(push.relations(upstream).getFirst().rows()).isEqualTo(links.rows());
            runtime.save(changeAmount(TARGET, first.id(), "2", false));
            assertThat(gateway.read(SOURCE, 1, source).header().version()).isEqualTo(3);
            runtime.save(changeAmount(TARGET, first.id(), "4", true));
            assertThat(push.relations(upstream).getFirst().rows()).filteredOn(row -> row.deleted()).hasSize(1);
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "9");
            runtime.delete(new BillCommandForm(TARGET, 1, first.id(), 3));
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "5");
            assertThat(push.relations(downstream)).filteredOn(item -> item.deleted()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(first.id()));
            assertThrows(BizException.class, () -> push.execute(request));
            assertThrows(BizException.class, () -> runtime.delete(new BillCommandForm(SOURCE, 1, source, 5)));
            assertThrows(BizException.class, () -> runtime.save(changeAmount(SOURCE, source, "3", true)));
            runtime.submit(changeAmount(TARGET, second.id(), "7", false));
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "9");
        });
    }

    @Test
    void publishingANewVersionDoesNotBypassTheRepeatPolicyOrRewriteHistory() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var request = publishPush(source, false);
            var push = context.getBean(BillPushService.class);
            var receipt = push.execute(request);
            var previous = rules.detail(new ConversionIdForm(request.ruleId()));
            var saved = rules.save(new ConversionSaveForm(previous.id(), previous.version(), previous.number(), "新版规则", json.readValue(RULE, ConversionRuleForm.class)));
            rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
            assertThat(push.options(new PushOptionsForm(SOURCE, source, 1L, 1, request.businessDate()))).isEmpty();
            assertThat(push.execute(request).replayed()).isTrue();
            assertThrows(BizException.class, () -> push.execute(new PushExecuteForm(SOURCE, source, 1L, 1, request.businessDate(), request.ruleId(), 2, UUID.randomUUID().toString())));
            assertThrows(BizException.class, () -> push.execute(new PushExecuteForm(SOURCE, source, 1L, 0, request.businessDate().plusDays(1), request.ruleId(), 1, request.requestId())));
            assertThrows(BizException.class, () -> push.execute(new PushExecuteForm(SOURCE, source, 2L, 0, request.businessDate(), request.ruleId(), 1, request.requestId())));
            context.getBean(BillRuntimeService.class).delete(new BillCommandForm(TARGET, 1, receipt.id(), 0));
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "0");
            assertThat(push.options(new PushOptionsForm(SOURCE, source, 1L, 2, request.businessDate()))).singleElement()
                    .satisfies(option -> assertThat(option.publishedVersion()).isEqualTo(2));
        });
    }

    @Test
    void replayRequiresSourceSaveOnlyForTheOriginalRulesWritebackBindings() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var push = context.getBean(BillPushService.class);
            var original = publishPush(source, true);
            push.execute(original);
            var previous = rules.detail(new ConversionIdForm(original.ruleId()));
            var noWriteback = json.readValue(RULE.replace("\"plugins\":[]", "\"plugins\":[],\"allowRepeat\":true"), ConversionRuleForm.class);
            var saved = rules.save(new ConversionSaveForm(previous.id(), previous.version(), previous.number(), "新版不反写", noWriteback));
            var release = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));

            // 两端仍可读取且有目标保存权限。新版可以新增和重放，旧版不能借新版配置绕过源单保存权限。
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of("sys:base:convertfrom:listPage", "sys:base:convertfrom:detail",
                    "sys:base:convertto:listPage", "sys:base:convertto:detail", "sys:base:convertto:save"));
            var current = new PushExecuteForm(SOURCE, source, 1L, 1, original.businessDate(), release.id(), release.publishedVersion(), UUID.randomUUID().toString());
            var receipt = push.execute(current);
            assertThat(push.execute(current).id()).isEqualTo(receipt.id());
            var history = push.relations(new PushRelationsForm(SOURCE, source, 1L));
            assertThat(history).extracting(item -> item.ruleName()).containsExactlyInAnyOrder(previous.name(), release.name());
            assertThat(history).allSatisfy(item -> assertThat(item.rows()).hasSize(2));
            assertThat(push.relations(new PushRelationsForm(TARGET, receipt.id(), 1L)))
                    .singleElement().satisfies(item -> assertThat(item.editable()).isFalse());
            var denied = assertThrows(BizException.class, () -> push.execute(original));
            assertThat(denied.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
        });
    }

    @Test
    void rejectsIneligibleWritebackAndRechecksBothPermissionsBeforeReplayOrDisclosure() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var request = publishPush(source, true);
            var push = context.getBean(BillPushService.class);
            var invalid = json.readValue(RULE.replace("\"plugins\":[]", """
                    "plugins":[],"writebacks":[{"sourceFieldId":"total","targetFieldId":"total"}]
                    """), ConversionRuleForm.class);
            assertThat(rules.validate(new ConversionValidateForm(invalid))).anyMatch(item -> "writeback".equals(item.scope()));
            var receipt = push.execute(request);
            when(user.isAdministrator()).thenReturn(false);
            var auth = context.getBean(UserAuthorizationAccessor.class);
            when(auth.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:convertfrom:listPage", "sys:base:convertfrom:detail", "sys:base:convertfrom:save"));
            assertThat(push.relations(new PushRelationsForm(SOURCE, source, 1L))).isEmpty();
            assertThat(push.options(new PushOptionsForm(SOURCE, source, 1L, 1, request.businessDate()))).isEmpty();
            assertThrows(BizException.class, () -> push.execute(request));
            assertThrows(BizException.class, () -> push.relations(new PushRelationsForm(TARGET, receipt.id(), 1L)));
        });
    }

    @Test
    void linkedCallbackRunsInTheSaveTransactionButNotDuringSimulationOrReplay() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var rule = json.readValue(RULE.replace("\"plugins\":[]", """
                "plugins":[{"key":"verify.linked.v1","enabled":true,"bindings":{"note":"note"}}],
                "writebacks":[{"sourceFieldId":"received","targetFieldId":"total"}]
                """), ConversionRuleForm.class);
            var saved = rules.save(new ConversionSaveForm(null, null, "linked_push", "核对入账", rule));
            var published = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
            var day = LocalDate.of(2030, 4, 2);
            var trial = rules.simulate(new ConversionSimulationForm(rule, List.of(), source, 0, 1L, day));
            assertThat(trial.status()).isEqualTo("PARTIAL");
            assertThat(trial.skipped()).anyMatch(text -> text.contains("核对入账"));
            assertThat(trial.head().values()).containsEntry("total", "5");
            assertThat(callbacks).isZero();

            var push = context.getBean(BillPushService.class);
            var command = new PushExecuteForm(SOURCE, source, 1L, 0, day, published.id(), published.publishedVersion(), UUID.randomUUID().toString());
            var nested = new TransactionTemplate(database.transaction.getTransactionManager());
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            var failure = assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> push.execute(command)));
            assertThat(failure.getMsg()).contains("核对入账失败");
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "0");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Integer.class)).isZero();
            var result = push.execute(command);
            assertThat(push.execute(command).id()).isEqualTo(result.id());
            assertThat(callbacks).isEqualTo(2);
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "5");
        });
    }

    @Test
    void hiddenWritebackAmountRollsBackLineChangesButDeletingReversesTheRecordedContribution() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var receipt = context.getBean(BillPushService.class).execute(publishPush(source, true));
            context.getBean(BillFieldAccessService.class).save(new BillFieldAccessForm(TARGET, 1, 0,
                    List.of(new BillFieldAccessForm.Grant("total", List.of(), List.of()))));
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of("sys:base:convertfrom:listPage", "sys:base:convertfrom:detail", "sys:base:convertfrom:save",
                    "sys:base:convertto:listPage", "sys:base:convertto:detail", "sys:base:convertto:save", "sys:base:convertto:delete"));
            var runtime = context.getBean(BillRuntimeService.class);
            var edit = changeAmount(TARGET, receipt.id(), "6", false);
            assertThat(edit.values()).doesNotContainKey("total");
            var nested = new TransactionTemplate(database.transaction.getTransactionManager());
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            var failure = assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> runtime.save(edit)));
            assertThat(failure.getMsg()).contains("无法读取原反写绑定");
            var target = gateway.read(TARGET, 1, receipt.id());
            assertThat(target.header().version()).isZero();
            assertThat(target.entries().get("lines")).extracting(row -> row.data().values().get("amount")).containsExactly("2", "3");
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "5");
            runtime.delete(new BillCommandForm(TARGET, 1, receipt.id(), 0));
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "0");
        });
    }

    @Test
    void automaticBackfillCannotBypassAnActiveContributionButManualCorrectionStillWritesBack() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 允许人工补录的目标金额没有初值，下推时已经作为零贡献登记。
            String editable = TARGET_MODEL.replace(",\"rules\":{\"sumFieldId\":\"quantity\"}", "");
            long source = createSource(writebackModel(), editable);
            var push = context.getBean(BillPushService.class).execute(publishPush(source, true));
            var independent = gateway.createDraft(TARGET, 1, new BillDraft(1L, LocalDate.of(2030, 4, 2), Map.of(), Map.of("lines", List.of())));
            var designs = context.getBean(BillDesignService.class);
            var delivery = context.getBean(BillDelivery.class);
            var definition = json.readValue(editable.replace("\"column\":\"total\"", "\"column\":\"total\",\"required\":true"), BillDefinitionForm.class);
            var current = designs.detail(new BillDesignForm(TARGET, null, null));
            var fills = List.of(new BillEvolution.Fill("total", "FIXED", "8", List.of()));
            try (var permissions = mockStatic(StpUtil.class)) {
                permissions.when(() -> StpUtil.hasPermission(BillDesignPermission.BACKFILL)).thenReturn(true);
                designs.save(new BillDesignForm(TARGET, current.version(), definition, null, fills, null, null));
                var plan = delivery.planDraft(TARGET, Map.of());
                assertThat(plan.evolution().issues()).anyMatch(reason -> reason.contains("反写金额"));
                assertThat(plan.evolution().steps()).filteredOn(step -> "BACKFILL".equals(step.kind())).singleElement().satisfies(step -> {
                    assertThat(step.affected()).isEqualTo(2);
                    assertThat(step.passed()).isOne();
                });
                assertThat(assertThrows(BizException.class, () -> delivery.publishDraft(plan)).getMsg()).contains("反写金额");
                assertThat(gateway.read(TARGET, 1, push.id()).head().values()).containsEntry("total", null);
                assertThat(gateway.read(TARGET, 1, independent).head().values()).containsEntry("total", null);
                assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "0");
                assertThat(jdbc.queryForObject("SELECT sum(contribution) FROM t_sys_bill_push_amount", Integer.class)).isZero();

                var edit = changeAmount(TARGET, push.id(), "3", false);
                var values = new LinkedHashMap<>(edit.values());
                values.put("total", "4");
                context.getBean(BillRuntimeService.class).save(edit.withData(values, edit.entries()));
                assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "4");
                assertThat(jdbc.queryForObject("SELECT sum(contribution) FROM t_sys_bill_push_amount", Integer.class)).isEqualTo(4);
                // 同一字段的独立草稿没有反写关系，仍可以在后续协同发布中补齐。
                var revised = delivery.planDraft(TARGET, Map.of());
                assertThat(revised.evolution().issues()).isEmpty();
                assertThat(revised.evolution().steps()).filteredOn(step -> "BACKFILL".equals(step.kind())).singleElement()
                        .satisfies(step -> assertThat(step.passed()).isOne());
            }
        });
    }

    @Test
    void writebackFailureRollsBackTheTargetItsRowsAndTheRequestTogether() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var request = publishPush(source, true);
            var push = context.getBean(BillPushService.class);
            var first = push.execute(request);
            var nested = new TransactionTemplate(database.transaction.getTransactionManager());
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            var runtime = context.getBean(BillRuntimeService.class);
            assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> runtime.save(changeAmount(TARGET, first.id(), "22", false))));
            assertThat(gateway.read(TARGET, 1, first.id()).head().values()).containsEntry("total", "5");
            assertThat(jdbc.queryForObject("SELECT sum(contribution) FROM t_sys_bill_push_amount", Integer.class)).isEqualTo(5);
            for (int version = 1; version <= 3; version++) {
                push.execute(new PushExecuteForm(SOURCE, source, 1L, version, request.businessDate(), request.ruleId(), 1, UUID.randomUUID().toString()));
            }
            var rejected = new PushExecuteForm(SOURCE, source, 1L, 4, request.businessDate(), request.ruleId(), 1, UUID.randomUUID().toString());
            var failure = assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> push.execute(rejected)));
            assertThat(failure.getMsg()).contains("反写");
            assertThat(gateway.read(SOURCE, 1, source).head().values()).containsEntry("received", "20");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push", Integer.class)).isEqualTo(4);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push_row", Integer.class)).isEqualTo(8);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto", Integer.class)).isEqualTo(4);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_convertto_line", Integer.class)).isEqualTo(8);
        });
    }

    @Test
    void changingAnActiveAccumulatorToManualInputIsRejectedDuringPublication() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long source = sourceForPush();
            var request = publishPush(source, false);
            var runtime = context.getBean(BillRuntimeService.class);
            runtime.submit(changeAmount(SOURCE, source, "3", false));
            var push = context.getBean(BillPushService.class);
            var submitted = new PushExecuteForm(SOURCE, source, 1L, 1, request.businessDate(), request.ruleId(), 1, request.requestId());
            push.execute(submitted);
            var updated = gateway.read(SOURCE, 1, source);
            assertThat(updated.header().billStatus()).isEqualTo("B");
            assertThat(updated.head().values()).containsEntry("received", "5");
            var designs = context.getBean(BillDesignService.class);
            var current = designs.detail(new BillDesignForm(SOURCE, null, null));
            var modified = json.readValue(json.writeValueAsString(current.definition()).replace("\"readOnly\":true", "\"readOnly\":false"), BillDefinitionForm.class);
            var saved = designs.save(new BillDesignForm(SOURCE, current.version(), modified));
            var publish = new BillDesignForm(SOURCE, saved.version(), null);
            assertThat(assertThrows(BizException.class, () -> designs.plan(publish)).getMsg()).contains("反写字段用途");
            assertThat(assertThrows(BizException.class, () -> designs.publish(publish)).getMsg()).contains("反写字段用途");
        });
    }

    @Test
    void deliveryRebindsVersionsWithoutWritingDuringPlanningAndKeepsExistingDrafts() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            createSource();
            var delivery = context.getBean(ConversionDelivery.class);
            String key = "expense_delivery";
            var item = new ConversionDelivery.Item(key, "费用转换", SOURCE, TARGET, 8, 8, 4, false, null);
            var portable = RULE.replace("\"version\":1", "\"version\":8")
                    .replace("\"kind\":\"LITERAL\",\"literal\":\"98703\"", "\"kind\":\"FIELD\",\"scope\":\"head\",\"fieldId\":\"item\"");
            var resource = new ConversionDelivery.Resource(item, portable);
            var candidates = Map.of(SOURCE, gateway.lockDefinition(SOURCE, 1), TARGET, gateway.lockDefinition(TARGET, 1));
            var plan = delivery.plan(resource, candidates);
            assertThat(plan.previousVersion()).isZero();
            assertThat(plan.previous()).isNull();
            assertThat(plan.version()).isEqualTo(1);
            assertThat(plan.changed()).isTrue();
            assertThat(delivery.find(key)).isNull();

            delivery.lock(Set.of(key));
            delivery.install(resource, plan);
            var release = delivery.find(key);
            assertThat(release.item()).isEqualTo(new ConversionDelivery.Item(key, "费用转换", SOURCE, TARGET, 1, 1, 1, false, null));
            assertThat(delivery.published()).contains(release.item());
            assertThat(release.definition()).isEqualTo(plan.definition());
            var again = delivery.plan(resource, candidates);
            assertThat(again.changed()).isFalse();
            assertThat(again.previous()).isEqualTo(release.definition());
            assertThat(again.definition()).isEqualTo(again.previous());
            delivery.install(resource, again);
            assertThat(delivery.affected(Set.of(TARGET))).containsExactly(key);
            assertThat(delivery.affected(Set.of(SOURCE))).containsExactly(key);

            var newer = new ConversionDelivery.Resource(new ConversionDelivery.Item(key, "费用转换新版", SOURCE, TARGET, 8, 8, 5, false, null), portable);
            var update = delivery.plan(newer, candidates);
            assertThat(update.previousVersion()).isEqualTo(1);
            assertThat(update.previous()).isEqualTo(release.definition());
            assertThat(update.version()).isEqualTo(2);
            delivery.install(newer, update);
            assertThat(delivery.find(key).item().version()).isEqualTo(2);
            var local = rules.listPage(new ConversionPageForm(1, 10, key, SOURCE, TARGET, "sys", "base")).records().getFirst();
            rules.save(new ConversionSaveForm(local.id(), local.version(), key, "当地未发布修改", json.readValue(plan.definition(), ConversionRuleForm.class)));
            assertThat(delivery.find(key).item().changed()).isTrue();
            assertThat(delivery.find(key).item().name()).isEqualTo("费用转换新版");
            assertThat(delivery.published()).contains(delivery.find(key).item());
            assertThat(assertThrows(BizException.class, () -> delivery.plan(resource, candidates)).getMsg()).contains("草稿");
            assertThat(assertThrows(BizException.class, () -> delivery.install(resource, again)).getMsg()).contains("草稿");
            assertThat(rules.detail(new ConversionIdForm(local.id())).name()).isEqualTo("当地未发布修改");
        });
    }

    @Test
    void deliveryNeverExportsLocalReferenceIdsEvenWhenTheReferencedRecordExists() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            createSource();
            var delivery = context.getBean(ConversionDelivery.class);
            var draft = rules.save(new ConversionSaveForm(null, null, "local_rule", "本地资料", json.readValue(RULE, ConversionRuleForm.class)));
            assertThat(delivery.find(draft.number()).definition()).isNull();
            rules.publish(new ConversionPublishForm(draft.id(), draft.version()));
            assertThat(assertThrows(BizException.class, () -> delivery.find(draft.number())).getMsg()).contains("local_rule", "head.item", "本地基础资料").doesNotContain("98703");
        });
    }

    private long createSource() {
        return createSource(MODEL);
    }

    private long createSource(String sourceModel) {
        return createSource(sourceModel, TARGET_MODEL);
    }

    private long createSource(String sourceModel, String targetModel) {
        jdbc.update("INSERT INTO t_sys_basic_data_category(id,number,name,domain_id) SELECT 98701,'VERIFY_CONVERSION','转换费用项',id FROM t_sys_domain WHERE number='sys'");
        jdbc.update("""
                INSERT INTO t_sys_basic_data_item(id,category_id,number,name,number_path,name_path,is_leaf)
                VALUES (98702,98701,'ROAD','交通费','ROAD','交通费',true),(98703,98701,'TIP','补贴','TIP','补贴',true)
                """);
        var designs = context.getBean(BillDesignService.class);
        for (var model : List.of(sourceModel, targetModel)) {
            var definition = json.readValue(model, BillDefinitionForm.class);
            var saved = designs.save(new BillDesignForm(null, null, definition));
            designs.publish(new BillDesignForm(definition.objectKey(), saved.version(), null));
        }
        var draft = new BillDraft(1L, LocalDate.of(2030, 3, 1), Map.of("kind", "98702"), Map.of("lines", List.of(Map.of("amount", "2"), Map.of("amount", "3"))));
        return gateway.createDraft(SOURCE, 1, draft);
    }

    // 并发用例必须真实提交。仅注册测试提供方并复用已存在的功能身份，避免在事务外保留设计器发布的表和菜单。
    @BillDefinition(objectKey = "sys.base.org", name = "组织", version = 1)
    private record Organization(@BillField(id = "name", name = "组织名称", writable = true) String name) {
    }

    @Test
    void installationReservesMissingRuleNumbersAgainstConcurrentDraftCreation() throws Exception {
        var rule = json.readValue("""
                {"schemaVersion":1,"source":{"objectKey":"sys.base.org","version":1},"target":{"objectKey":"sys.base.org","version":1},
                 "bizDate":{"kind":"HEADER","key":"bizDate"},"entries":[],"mappings":[],"plugins":[]}
                """, ConversionRuleForm.class);
        var delivery = context.getBean(ConversionDelivery.class);
        String number = "delivery_race_" + UUID.randomUUID().toString().replace("-", "");
        try {
            database.verifyContention(() -> delivery.lock(Set.of(number)), () -> rules.save(new ConversionSaveForm(null, null, number, "本地新建", rule)));
            assertThat(delivery.find(number).item().version()).isZero();
        } finally {
            jdbc.update("DELETE FROM t_sys_bill_conversion WHERE number=?", number);
        }
    }

    @Test
    void waitingPublisherCannotPublishAnotherEditorsVersion() {
        var rule = json.readValue("""
                {"schemaVersion":1,"source":{"objectKey":"sys.base.org","version":1},"target":{"objectKey":"sys.base.org","version":1},
                 "bizDate":{"kind":"HEADER","key":"bizDate"},"entries":[],"mappings":[],"plugins":[]}
                """, ConversionRuleForm.class);
        var first = rules.save(new ConversionSaveForm(null, null, "conversion_race", "初稿", rule));
        try {
            var edit = new ConversionSaveForm(first.id(), first.version(), first.number(), "修改后的规则", rule);
            var publish = new ConversionPublishForm(first.id(), first.version());
            var failure = assertThrows(ExecutionException.class, () -> database.verifyContention(() -> rules.save(edit), () -> rules.publish(publish)));
            assertThat(failure.getCause()).isInstanceOfSatisfying(BizException.class, cause -> assertThat(cause.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode()));
            var latest = rules.detail(new ConversionIdForm(first.id()));
            assertThat(latest.name()).isEqualTo(edit.name());
            assertThat(latest.version()).isEqualTo(first.version() + 1);
            assertThat(latest.publishedVersion()).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_conversion_release WHERE rule_id=?", Long.class, first.id())).isZero();
        } finally {
            jdbc.update("DELETE FROM t_sys_bill_conversion_release WHERE rule_id=?", first.id());
            jdbc.update("DELETE FROM t_sys_bill_conversion WHERE id=?", first.id());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void concurrentPushCreatesOneTargetAndOnlyReplaysTheSameRequest(boolean sameRequest) throws Exception {
        // 使用代码单据隔离源单的排他行锁，确认真正串行化的是请求或规则。同请求时允许重复下推，不能依靠规则去重。
        var rule = json.readValue("""
                {"schemaVersion":1,"source":{"objectKey":"sys.base.org","version":1},"target":{"objectKey":"sys.base.org","version":1},
                 "bizDate":{"kind":"HEADER","key":"bizDate"},"entries":[],"mappings":[],"plugins":[],"allowRepeat":%s}
                """.formatted(sameRequest), ConversionRuleForm.class);
        var provider = context.getBean(CodeBillPreparation.class);
        var date = LocalDate.of(2030, 4, 2);
        var head = new BillDocument.Data(Map.of("name", "测试组织"), Map.of());
        when(provider.read(991L)).thenReturn(new BillDocument(new BillPage.Item(991L, 0, "FROM-991", date, "B"), head, Map.of()));
        when(provider.createDraft(any(BillDraft.class))).thenReturn(992L);
        when(provider.read(992L)).thenReturn(new BillDocument(new BillPage.Item(992L, 0, "TO-992", date, "A"), head, Map.of()));
        when(provider.lookup(Set.of(992L))).thenReturn(Map.of(992L, new BillLookup.Item("TO-992", true)));
        var push = context.getBean(BillPushService.class);
        var saved = rules.save(new ConversionSaveForm(null, null, "push_race", "并发下推", rule));
        try {
            var release = rules.publish(new ConversionPublishForm(saved.id(), saved.version()));
            var first = new PushExecuteForm("sys.base.org", 991L, 1L, 0, date, release.id(), release.publishedVersion(), UUID.randomUUID().toString());
            Runnable create = () -> assertThat(push.execute(first)).isEqualTo(new PushReceiptVO("sys.base.org", "组织", 992L, "TO-992", true, false));
            if (sameRequest) {
                database.verifyContention(create, () -> assertThat(push.execute(first)).isEqualTo(new PushReceiptVO("sys.base.org", "组织", 992L, "TO-992", true, true)));
            } else {
                var other = new PushExecuteForm("sys.base.org", 991L, 1L, 0, date, release.id(), release.publishedVersion(), UUID.randomUUID().toString());
                var failure = assertThrows(ExecutionException.class, () -> database.verifyContention(create, () -> push.execute(other)));
                assertThat(failure.getCause()).isInstanceOf(BizException.class).hasMessageContaining("不允许重复下推");
            }
            verify(provider).createDraft(any(BillDraft.class));
            assertThat(jdbc.queryForList("SELECT request_id FROM t_sys_bill_push WHERE rule_id=?", String.class, saved.id())).containsExactly(first.requestId());
        } finally {
            database.transaction.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM t_sys_bill_push WHERE rule_id=?", saved.id());
                jdbc.update("DELETE FROM t_sys_bill_conversion_release WHERE rule_id=?", saved.id());
                jdbc.update("DELETE FROM t_sys_bill_conversion WHERE id=?", saved.id());
            });
        }
    }
}
