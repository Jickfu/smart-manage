package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.development.billdesign.contract.BillDefinition;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillField;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.CodeBillOperations;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 经真实事务代理验证草稿、发布指针、业务命令和失败回滚。测试数据只在隔离库及回滚的事务内存在。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillPublicationPostgresTests {
    @EnableTransactionManagement
    static class Transactions {
    }
    private static final String KEY = "sys.base.triptest";
    private static final String MODEL = """
    {"objectKey":"sys.base.triptest","name":"行程计划",
     "entities":[{"id":"head","key":"head","name":"单头","tableName":"t_sys_triptest","fields":[
        {"id":"reason","key":"reason","column":"reason","name":"事由","type":"TEXT","maxLength":255,"required":true},
        {"id":"start","key":"start","column":"start_date","name":"开始","type":"DATE"},
        {"id":"end","key":"end","column":"end_date","name":"结束","type":"DATE"}]}],
     "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
        {"id":"reasonInput","type":"Field","fieldId":"reason"},{"id":"startInput","type":"Field","fieldId":"start"},{"id":"endInput","type":"Field","fieldId":"end"}]}]},
     "operations":["save","submit","delete"],"listFields":["reason"],"plugins":[
       {"id":"trim","key":"trimText","event":"save.beforeWrite","enabled":true,"bindings":{"text":"reason"}},
       {"id":"dates","key":"dateOrder","event":"submit.validate","enabled":true,"bindings":{"start":"start","end":"end"}}]}
    """;
    private static final String REPORT = "sys.base.tripreport";
    private static final String REPORT_MODEL = """
       {"objectKey":"sys.base.tripreport","name":"出差报告","operations":["save","submit"],"plugins":[],"listFields":["plan"],
        "listView":{"columns":[{"id":"source","path":"plan"},{"id":"startCol","path":"plan.field:start"},{"id":"othersCol","path":"others.field:start"}],"common":["plan"],"quick":[],"advanced":[],"fixedFilters":[],"defaultFilters":[]},
        "entities":[{"id":"header","key":"head","name":"基本信息","tableName":"t_sys_tripreport","fields":[
          {"id":"period","key":"period","column":"period","name":"月份","type":"TEXT"},
          {"id":"plan","key":"trip","column":"trip_id","name":"行程","type":"REFERENCE","target":"BILL",
           "objectRef":{"objectKey":"sys.base.triptest","version":1,"nameFieldId":"reason","properties":[
             {"id":"field:start","name":"出发日期","type":"DATE"},{"id":"billStatus","name":"状态","type":"TEXT"}]},
           "rules":{"filter":{"attribute":"field:start","operator":"PREFIX","fieldId":"period"}}},
          {"id":"others","key":"others","column":"other_ids","name":"相关行程","type":"MULTI_REFERENCE","target":"BILL",
           "objectRef":{"objectKey":"sys.base.triptest","version":1,"properties":[{"id":"field:start","name":"出发日期","type":"DATE"}]},
           "rules":{"display":"both","filter":{"attribute":"field:start","operator":"EQ","value":"2030-02-01"}}},
          {"id":"summary","key":"summary","column":"summary","name":"事由","type":"TEXT",
           "rules":{"defaultSource":"REFERENCE","defaultFieldId":"plan","referenceProperty":"name"}},
          {"id":"departure","key":"departure","column":"departure","name":"出发日期","type":"DATE",
           "rules":{"defaultSource":"REFERENCE","defaultFieldId":"plan","referenceProperty":"field:start"}}]}],
        "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
          {"id":"dateInput","type":"Field","fieldId":"period"},{"id":"tripInput","type":"Field","fieldId":"plan"},
          {"id":"otherInput","type":"Field","fieldId":"others"},{"id":"textInput","type":"Field","fieldId":"summary"},
          {"id":"startInput","type":"Field","fieldId":"departure"}]}]}}
       """;
    private final DeleteObserver observer = new DeleteObserver();
    private final CodeBillOperations codeProvider = mock(CodeBillOperations.class);

    @BillDefinition(objectKey = "sys.base.code-order", name = "登记的订单", version = 2, entries = @BillDefinition.Entry(id = "lines", key = "lines", name = "明细", type = OrderRow.class))
    private record Order(@BillField(id = "subject", name = "摘要", writable = true) String subject) {
    }

    private record OrderRow(@BillField(id = "item", name = "项目", writable = true) String item) {
    }
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final JsonMapper json = JsonMapper.builder().build();
    private final CurrentUserContext user = mock(CurrentUserContext.class);
    private final UserAuthorizationAccessor grants = mock(UserAuthorizationAccessor.class);
    private PostgresWriteFixture database;
    private BillDesignService designs;
    private BillRuntimeService bills;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setup() throws Exception {
        database = new PostgresWriteFixture(BillDesignMapper.class);
        var session = database.session();
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenReturn(1L);
        GlobalConfigUtils.getGlobalConfig(session.getConfiguration()).setMetaObjectHandler(new BaseEntityAuditMetaObjectHandler(operator));
        var mapper = session.getMapper(BillDesignMapper.class);
        jdbc = database.jdbc;
        when(user.getUserId()).thenReturn(1L);
        when(user.getOrgId()).thenReturn(1L);
        when(user.isAdministrator()).thenReturn(true);
        context.register(Transactions.class);
        doReturn(Order.class).when(codeProvider).type();
        context.registerBean(CodeBillOperations.class, () -> codeProvider);
        context.registerBean(BillDesignMapper.class, () -> mapper);
        context.registerBean(CurrentUserContext.class, () -> user);
        context.registerBean(UserAuthorizationAccessor.class, () -> grants);
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(JsonMapper.class, () -> json);
        context.registerBean(PlatformTransactionManager.class, () -> database.transaction.getTransactionManager());
        context.registerBean(FailAfterWrite.class, FailAfterWrite::new);
        context.registerBean(DeleteObserver.class, () -> observer);
        context.scan("sm.domain.sys.development.billdesign.service", "sm.domain.sys.development.billdesign.plugin");
        context.refresh();
        designs = context.getBean(BillDesignService.class);
        bills = context.getBean(BillRuntimeService.class);
    }

    @AfterEach
    void close() {
        context.close();
    }

    @Test
    void publishAndExecuteWithoutLeakingPhysicalBindings() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var draft = designs.save(draft(MODEL, null));
            assertEquals(0, draft.publishedVersion());
            var first = new BillDesignForm(KEY, draft.version(), null);
            assertFalse(designs.plan(first).isEmpty());
            assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_triptest')::text", String.class));
            var published = designs.publish(first);
            assertEquals(1, published.publishedVersion());
            assertEquals(published.definition(), published.installed());
            assertEquals(published.installed(), designs.detail(first).installed());
            assertEquals(1, designs.publish(new BillDesignForm(KEY, published.version(), null)).publishedVersion());
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_menu WHERE component='sys/base/triptest'", Integer.class));
            var page = bills.definition(new BillCommandForm(KEY, null, null, null));
            String projection = json.writeValueAsString(page.definition());
            assertFalse(projection.contains("\"tableName\""));
            assertFalse(projection.contains("\"column\""));
            assertFalse(projection.contains("t_sys_triptest"));
            assertTrue(page.definition().plugins().isEmpty());
            Long id = Long.valueOf(bills.save(command(null, null, "  交流  ", "2030-02-03")));
            var detail = new BillCommandForm(KEY, 1, id, 0);
            assertEquals("交流", bills.detail(detail).values().get("reason"));
            var list = new BillListForm();
            list.setObjectKey(KEY);
            list.setPublishedVersion(1);
            assertEquals(1, bills.listPage(list).getTotal());
            assertEquals(id.toString(), bills.submit(command(id, 0, "交流", "2030-02-03")));
            assertEquals("B", bills.detail(detail).billStatus());
            var changed = designs.save(draft(MODEL.replace("行程计划", "变更名称"), published.version()));
            assertEquals("行程计划", bills.definition(detail).definition().name());
            assertEquals("行程计划", changed.installed().name());
            jdbc.update("UPDATE t_sys_menu SET name='行程快捷入口',version=version+1 WHERE component='sys/base/triptest'");
            var descriptor = context.getBean(BillObjectCatalogService.class).describe(first.objectKey());
            assertEquals("METADATA", descriptor.definitionSource());
            assertEquals("行程计划", descriptor.name());
            assertEquals(3, descriptor.fields().size());
            assertEquals(1, descriptor.version());
            assertEquals(2, designs.publish(new BillDesignForm(KEY, changed.version(), null)).publishedVersion());
            assertEquals("行程快捷入口", jdbc.queryForObject("SELECT name FROM t_sys_menu WHERE component='sys/base/triptest'", String.class));
            assertEquals("变更名称-保存", jdbc.queryForObject("SELECT name FROM t_sys_permission WHERE number='sys:base:triptest:save'", String.class));
            assertThrows(BizException.class, () -> bills.detail(detail));
        });
        assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_triptest')::text", String.class));
    }

    @Test
    void multiReferenceOwnershipCoversRelationTable() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String label = "单".repeat(95) + "𠮷据名";
            String model = MODEL.replace("\"type\":\"DATE\"", "\"type\":\"MULTI_REFERENCE\",\"target\":\"USER\"")
                    .replace("单头", label)
                    .replace("\"key\":\"dateOrder\",\"event\":\"submit.validate\",\"enabled\":true,\"bindings\":{\"start\":\"start\",\"end\":\"end\"}", "\"key\":\"trimKeyword\",\"event\":\"list.beforeQuery\",\"enabled\":true,\"bindings\":{}");
            var saved = designs.save(draft(model, null));
            designs.publish(new BillDesignForm(KEY, saved.version(), null));
            assertEquals("RELATION", jdbc.queryForObject("SELECT object_role FROM t_sys_feature_data_object WHERE object_name='t_sys_triptest_refs'", String.class));
            assertEquals(label, jdbc.queryForObject("SELECT display_name FROM t_sys_feature_data_object WHERE object_name='t_sys_triptest'", String.class));
            assertEquals("单".repeat(95) + "𠮷多选引用", jdbc.queryForObject("SELECT display_name FROM t_sys_feature_data_object WHERE object_name='t_sys_triptest_refs'", String.class));
        });
    }

    private static String withScope(boolean locked) {
        String scope = """
                {"id":"scope","key":"scope","column":"scope","name":"出差范围","type":"TEXT",
                 "rules":{"readOnly":%s,"submitRequired":true,"defaultValue":"国内"}},
                """.formatted(locked);
        return MODEL.replace("\"fields\":[", "\"fields\":[" + scope)
                .replace("\"type\":\"FieldPanel\",\"children\":[", "\"type\":\"FieldPanel\",\"children\":[{\"id\":\"scopeInput\",\"type\":\"Field\",\"fieldId\":\"scope\"},");
    }

    @Test
    void planAndPublishProtectDraftsCreatedAfterAnEarlierPlan() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            var saved = designs.save(draft(withScope(true), release.version()));
            var request = new BillDesignForm(KEY, saved.version(), null);
            assertFalse(designs.plan(request).isEmpty());
            bills.save(command(null, null, "交流", "2030-02-03"));
            assertTrue(assertThrows(BizException.class, () -> designs.plan(request)).getMessage().contains("出差范围"));
            assertTrue(assertThrows(BizException.class, () -> designs.publish(request)).getMessage().contains("暂存"));
            assertEquals(1, designs.detail(request).publishedVersion());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pg_attribute WHERE attrelid='public.t_sys_triptest'::regclass AND attname='scope'", Integer.class));
        });
    }

    @Test
    void editableUpgradePermitsManualCompletionAndNeverBackfillsExistingRows() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            long id = Long.parseLong(bills.save(command(null, null, "交流", "2030-02-03")));
            var editable = designs.save(draft(withScope(false), release.version()));
            var next = designs.publish(new BillDesignForm(KEY, editable.version(), null));
            var record = bills.detail(new BillCommandForm(KEY, 2, id, 0));
            assertNull(record.values().get("scope"));
            var values = new HashMap<>(record.values());
            values.put("scope", "境外");
            bills.submit(new BillSaveForm(KEY, 2, 1L, id, 0, record.bizDate(), values, Map.of()));
            var locked = designs.save(draft(withScope(true), next.version()));
            designs.publish(new BillDesignForm(KEY, locked.version(), null));
            assertEquals("境外", bills.detail(new BillCommandForm(KEY, 3, id, 1)).values().get("scope"));
        });
    }

    @Test
    void upgradeDoesNotBlockOrBackfillSubmittedBills() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            long id = Long.parseLong(bills.submit(command(null, null, "交流", "2030-02-03")));
            var locked = designs.save(draft(withScope(true), release.version()));
            var request = new BillDesignForm(KEY, locked.version(), null);
            assertFalse(designs.plan(request).isEmpty());
            designs.publish(request);
            assertNull(bills.detail(new BillCommandForm(KEY, 2, id, 0)).values().get("scope"));
        });
    }

    @Test
    void requiredSourceCannotBeClearedToUnlockAnExistingDraft() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            bills.save(command(null, null, "交流", "2030-02-03"));
            String conditional = withScope(false).replace("\"readOnly\":false", "\"readOnlyWhen\":{\"fieldId\":\"reason\",\"operator\":\"NOT_EMPTY\"}");
            var saved = designs.save(draft(conditional, release.version()));
            assertTrue(assertThrows(BizException.class, () -> designs.plan(new BillDesignForm(KEY, saved.version(), null))).getMessage().contains("出差范围"));
        });
    }

    @Test
    void increasingMinimumOfAnEditableSourceCanLockAnUnchangedField() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String tags = """
                    {"id":"tags","key":"tags","column":"tags","name":"标签","type":"MULTI_ENUM",
                     "options":[{"value":"air","label":"飞机"}],"rules":{"minCount":0}},
                    """;
            String initial = withScope(false).replace("\"readOnly\":false", "\"readOnlyWhen\":{\"fieldId\":\"tags\",\"operator\":\"NOT_EMPTY\"}")
                    .replace("\"fields\":[", "\"fields\":[" + tags)
                    .replace("\"type\":\"FieldPanel\",\"children\":[", "\"type\":\"FieldPanel\",\"children\":[{\"id\":\"tagsInput\",\"type\":\"Field\",\"fieldId\":\"tags\"},");
            designs.save(draft(initial, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            var base = command(null, null, "交流", "2030-02-03");
            var values = new HashMap<>(base.values());
            values.put("scope", null);
            values.put("tags", List.of());
            bills.save(new BillSaveForm(KEY, 1, 1L, null, null, base.bizDate(), values, Map.of()));
            var saved = designs.save(draft(initial.replace("\"minCount\":0", "\"minCount\":1"), release.version()));
            var request = new BillDesignForm(KEY, saved.version(), null);
            assertTrue(assertThrows(BizException.class, () -> designs.plan(request)).getMessage().contains("出差范围"));
            assertTrue(assertThrows(BizException.class, () -> designs.publish(request)).getMessage().contains("出差范围"));
        });
    }

    @Test
    void optionalSourceCanUnlockTheFieldUnlessAlsoLocked() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            bills.save(command(null, null, "交流", "2030-02-03"));
            String conditional = withScope(false).replace("\"readOnly\":false", "\"readOnlyWhen\":{\"fieldId\":\"start\",\"operator\":\"NOT_EMPTY\"}");
            var editable = designs.save(draft(conditional, release.version()));
            var second = designs.publish(new BillDesignForm(KEY, editable.version(), null));
            String lockSource = conditional.replace("\"column\":\"start_date\"", "\"column\":\"start_date\",\"rules\":{\"readOnly\":true}");
            var locked = designs.save(draft(lockSource, second.version()));
            assertTrue(assertThrows(BizException.class, () -> designs.plan(new BillDesignForm(KEY, locked.version(), null))).getMessage().contains("出差范围"));
        });
    }

    private static String withEntries(String model) {
        return model.replace("\"type\":\"DATE\"}]}]", """
                    "type":"DATE"}]},{"id":"costs","key":"costs","name":"费用","tableName":"t_sys_triptest_cost","fields":[
                    {"id":"item","key":"item","column":"item","name":"项目","type":"TEXT"}]}]
                    """).replace("\"type\":\"Flex\",\"children\":[", """
                    "type":"Flex","children":[{"id":"entries","type":"EntryTable","entityId":"costs","children":[{"id":"itemInput","type":"Field","fieldId":"item"}]},
                    """);
    }

    @Test
    void lockedDetailOnlyChecksExistingRowsOfSavedBills() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String model = withEntries(MODEL);
            var first = designs.save(draft(model, null));
            var release = designs.publish(new BillDesignForm(KEY, first.version(), null));
            String hidden = model.replace("\"column\":\"item\"", "\"column\":\"item\",\"rules\":{\"hidden\":true,\"minLength\":3}");
            var saved = designs.save(draft(hidden, release.version()));
            var request = new BillDesignForm(KEY, saved.version(), null);
            var command = command(null, null, "交流", "2030-02-03");
            var rows = List.of(new BillSaveForm.Row(null, Map.of("item", "短")));
            var withCost = new BillSaveForm(KEY, 1, 1L, null, null, command.bizDate(), command.values(), Map.of("costs", rows));
            bills.submit(withCost);
            bills.save(new BillSaveForm(KEY, 1, 1L, null, null, command.bizDate(), command.values(), Map.of("costs", List.of())));
            assertFalse(designs.plan(request).isEmpty());
            bills.save(withCost);
            assertTrue(assertThrows(BizException.class, () -> designs.plan(request)).getMessage().contains("项目"));
        });
    }

    @Test
    void structuralVerificationStillRejectsMissingNotNullAndUnexpectedConstraints() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            var request = new BillDesignForm(KEY, release.version(), null);
            jdbc.execute("ALTER TABLE public.t_sys_triptest ALTER COLUMN reason DROP NOT NULL");
            assertTrue(assertThrows(BizException.class, () -> designs.plan(request)).getMessage().contains("实际列"));
            jdbc.execute("ALTER TABLE public.t_sys_triptest ALTER COLUMN reason SET NOT NULL");
            assertFalse(designs.plan(request).isEmpty());
            jdbc.execute("ALTER TABLE public.t_sys_triptest ADD CONSTRAINT extra_check CHECK (length(reason) > 0)");
            assertTrue(assertThrows(BizException.class, () -> designs.plan(request)).getMessage().contains("实际约束"));
        });
    }

    @Test
    void failedAfterWriteMarksActualTransactionForRollback() {
        database.transaction.executeWithoutResult(status -> {
            String extra = MODEL.replace("\"plugins\":[", "\"plugins\":[{\"id\":\"fail\",\"key\":\"fail\",\"event\":\"save.afterWrite\",\"enabled\":true,\"bindings\":{}},");
            designs.save(draft(extra, null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            assertFalse(status.isRollbackOnly());
            assertThrows(IllegalStateException.class, () -> bills.save(command(null, null, "申请", "2030-02-03")));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_triptest", Integer.class));
            assertTrue(status.isRollbackOnly());
            // 让外层明确完成回滚，避免在捕获本次预期异常后尝试提交。
            status.setRollbackOnly();
        });
        assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_triptest')::text", String.class));
    }

    @Test
    void invalidDatesAreRejectedBeforeInsert() {
        database.transaction.executeWithoutResult(status -> {
            designs.save(draft(MODEL, null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            assertThrows(BizException.class, () -> bills.submit(command(null, null, "申请", "2028-01-01")));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_triptest", Integer.class));
            status.setRollbackOnly();
        });
    }

    @Test
    void definitionsAndRecordsRequireGrantsAndOwnership() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            var id = Long.valueOf(bills.save(command(null, null, "本人", "2030-02-03")));
            var request = new BillCommandForm(KEY, 1, id, 0);
            when(user.isAdministrator()).thenReturn(false);
            assertThrows(BizException.class, () -> bills.definition(request));
            when(user.getUserId()).thenReturn(2L);
            when(grants.permissionNumbers(2L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:detail"));
            assertFalse(bills.definition(request).permissions().contains("save"));
            when(grants.permissionNumbers(2L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:submit", "sys:base:triptest:save"));
            assertEquals(List.of("listPage"), bills.definition(request).permissions());
            when(grants.permissionNumbers(2L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:detail"));
            assertThrows(BizException.class, () -> bills.detail(request));
            assertThrows(BizException.class, () -> bills.save(command(null, null, "违规", "2030-02-03")));
        });
    }

    @Test
    void deletingCallsPluginsWithTheLockedValuesInPhaseOrder() {
        database.transaction.executeWithoutResult(status -> {
            String bindings = """
            "plugins":[
              {"id":"after","key":"observe","event":"delete.afterWrite","enabled":true,"bindings":{"text":"reason"}},
              {"id":"ignored","key":"observe","event":"delete.validate","enabled":false,"bindings":{"text":"reason"}},
              {"id":"guard","key":"observe","event":"delete.validate","enabled":true,"bindings":{"text":"reason"}},
            """;
            designs.save(draft(MODEL.replace("\"plugins\":[", bindings), null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            long id = Long.parseLong(bills.save(command(null, null, "  出差  ", "2030-02-03")));
            bills.delete(new BillCommandForm(KEY, 1, id, 0));
            assertEquals(List.of("delete.validate", "delete.afterWrite"), observer.eventsSeen);
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_triptest", Integer.class));
            status.setRollbackOnly();
        });
    }

    @Test
    void objectDirectoryAndOperationsUsePublishedVersionsAndOneTransaction() {
        var objects = context.getBean(BillObjectGateway.class);
        var catalog = context.getBean(BillObjectCatalogService.class);
        var query = new BillQuery(1, 10, null);
        assertThrows(IllegalStateException.class, () -> objects.query(KEY, 1, query));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String codeKey = "sys.base.code-order";
            jdbc.update("INSERT INTO t_sys_feature(id,feature_key,app_id,default_name) VALUES (-314561,'sys/base/code-order',31,'订单')");
            var saved = designs.save(draft(withEntries(withScope(true)), null));
            assertTrue(catalog.list().stream().noneMatch(item -> KEY.equals(item.objectKey())));
            var release = designs.publish(new BillDesignForm(KEY, saved.version(), null));
            designs.save(draft(withEntries(withScope(true)).replace("行程计划", "后续草稿"), release.version()));
            var summaries = catalog.list();
            assertTrue(summaries.stream().anyMatch(item -> KEY.equals(item.objectKey()) && "行程计划".equals(item.name()) && item.version() == 1));
            assertTrue(summaries.stream().anyMatch(item -> codeKey.equals(item.objectKey()) && "CODE".equals(item.definitionSource()) && item.version() == 2));
            // 仅平台构建可以没有任何代码提供方，仍应能查询发布对象。
            var metadataOnly = context.getBean(BillDesignMapper.class).objects(List.of());
            assertTrue(metadataOnly.stream().anyMatch(item -> KEY.equals(item.objectKey())));
            assertFalse(metadataOnly.stream().anyMatch(item -> codeKey.equals(item.objectKey())));
            assertEquals("lines", catalog.describe(codeKey).entries().getFirst().key());
            var descriptor = catalog.describe(KEY);
            assertEquals(List.of(BillDescriptor.Operation.values()), descriptor.operations());
            assertEquals("item", descriptor.entries().getFirst().fields().getFirst().key());
            assertFalse(json.writeValueAsString(descriptor).contains("t_sys_triptest"));
            var date = LocalDate.of(2030, 1, 1);
            var command = new BillDraft(1L, date, Map.of("reason", " 出差 "), Map.of("costs", List.of(Map.of("item", "车票"))));
            long id = objects.createDraft(KEY, 1, command);
            var source = objects.read(KEY, 1, id);
            assertEquals("A", source.header().billStatus());
            assertEquals("国内", source.head().values().get("scope"));
            assertEquals("出差", source.head().values().get("reason"));
            assertNull(source.head().values().get("end"));
            assertEquals(source.header(), objects.query(KEY, 1, query).records().getFirst());
            var line = source.entries().get("costs").getFirst();
            assertTrue(line.id() > 0);
            assertEquals("车票", line.data().values().get("item"));
            var target = new BillDraft(1L, date, Map.of("subject", source.head().values().get("reason")), Map.of("lines", List.of(line.data().values())));
            when(codeProvider.createDraft(target)).thenReturn(123L);
            assertEquals(123L, objects.createDraft(codeKey, 2, target));
            verify(codeProvider).createDraft(target);
            assertThrows(BizException.class, () -> objects.createDraft(codeKey, 1, target));
            assertThrows(BizException.class, () -> objects.query(KEY, 2, query));
            assertThrows(BizException.class, () -> objects.query(KEY, 1, new BillQuery(1, 101, null)));
            assertThrows(BizException.class, () -> objects.createDraft(KEY, 1, new BillDraft(2L, date, command.values(), command.entries())));
            assertThrows(BizException.class, () -> objects.createDraft(KEY, 1, new BillDraft(1L, date, Map.of("reason", "出差", "scope", "覆盖"), Map.of())));
            assertThrows(BizException.class, () -> objects.createDraft(KEY, 1, new BillDraft(1L, date, command.values(), Map.of("illegal", List.of()))));
            assertThrows(BizException.class, () -> objects.createDraft(KEY, 1, new BillDraft(1L, date, command.values(), Map.of("costs", List.of(Map.of("id", "123"))))));
            when(user.isAdministrator()).thenReturn(false);
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:triptest:listPage"));
            assertEquals(1, objects.query(KEY, 1, query).total());
            assertThrows(BizException.class, () -> objects.read(KEY, 1, id));
            assertThrows(BizException.class, () -> objects.createDraft(KEY, 1, command));
        });
        assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_triptest')::text", String.class));
    }

    @Test
    void disabledApplicationExcludesPublishedAndCodeObjectsFromDirectoryAndExecution() {
        var objects = context.getBean(BillObjectGateway.class);
        var catalog = context.getBean(BillObjectCatalogService.class);
        var query = new BillQuery(1, 10, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String codeKey = "sys.base.code-order";
            jdbc.update("INSERT INTO t_sys_feature(id,feature_key,app_id,default_name) VALUES (-314561,'sys/base/code-order',31,'订单')");
            designs.save(draft(MODEL, null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            // 先填充同一会话的目录和可用性结果，停用后不得返回 MyBatis 一级缓存中的旧结论。
            assertTrue(catalog.list().stream().anyMatch(item -> codeKey.equals(item.objectKey())));
            assertEquals("CODE", catalog.describe(codeKey).definitionSource());
            assertEquals("METADATA", catalog.describe(KEY).definitionSource());
            assertEquals(1, jdbc.update("UPDATE t_sys_app SET enabled=false WHERE id=31"));
            assertThrows(BizException.class, () -> objects.query(codeKey, 2, query));
            assertTrue(catalog.list().stream().noneMatch(item -> "base".equals(item.app())));
            for (String key : List.of(KEY, codeKey)) {
                var missing = assertThrows(BizException.class, () -> catalog.describe(key));
                assertEquals(ResultEnum.NOT_FOUND.getCode(), missing.getCode());
            }
            assertThrows(BizException.class, () -> objects.query(KEY, 1, query));
        });
    }

    static class DeleteObserver implements BillOperationPlugin {
        final List<String> eventsSeen = new java.util.ArrayList<>();

        public String key() {
            return "observe";
        }

        public String name() {
            return "删除观察";
        }

        public List<String> events() {
            return List.of("delete.validate", "delete.afterWrite");
        }

        public List<Parameter> parameters() {
            return List.of(new Parameter("text", "事由", List.of("TEXT")));
        }

        public Map<String, Object> apply(Invocation invocation) {
            assertEquals(Map.of("text", "出差"), invocation.arguments());
            assertThrows(UnsupportedOperationException.class, () -> invocation.arguments().clear());
            eventsSeen.add(invocation.event());
            return Map.of();
        }
    }

    @Test
    void numericReferenceFiltersMatchTheStoredValueDuringSelectionAndSave() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var objects = context.getBean(BillObjectGateway.class);
            var target = MODEL.replace("\"fields\":[", """
                    "fields":[{"id":"budget","key":"budget","column":"budget","name":"预算","type":"DECIMAL"},
                    """).replace("\"type\":\"FieldPanel\",\"children\":[", """
                    "type":"FieldPanel","children":[{"id":"budgetInput","type":"Field","fieldId":"budget"},
                    """);
            designs.save(draft(target, null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            var date = LocalDate.of(2030, 2, 4);
            long id = objects.createDraft(KEY, 1, new BillDraft(1L, date, Map.of("reason", "参会", "budget", "12.3"), Map.of()));
            var source = """
                {"objectKey":"sys.base.tripreport","name":"出差报告","operations":["save"],"plugins":[],"listFields":["plan"],
                 "entities":[{"id":"header","key":"head","name":"单头","tableName":"t_sys_tripreport","fields":[
                    {"id":"total","key":"total","column":"total","name":"合计","type":"DECIMAL","rules":{"sumFieldId":"cost"}},
                    {"id":"plan","key":"trip","column":"trip_id","name":"行程","type":"REFERENCE","target":"BILL",
                     "objectRef":{"objectKey":"sys.base.triptest","version":1,"properties":[{"id":"field:budget","name":"预算","type":"DECIMAL"}]},
                     "rules":{"filter":{"attribute":"field:budget","operator":"EQ","fieldId":"total"}}},
                    {"id":"serial","key":"serial","column":"serial_no","name":"序号","type":"INTEGER"},
                    {"id":"other","key":"other","column":"other_id","name":"其他行程","type":"REFERENCE","target":"BILL",
                     "objectRef":{"objectKey":"sys.base.triptest","version":1},"rules":{"filter":{"attribute":"id","operator":"EQ","fieldId":"serial"}}}]},
                   {"id":"lines","key":"lines","name":"明细","tableName":"t_sys_tripreport_item","fields":[
                    {"id":"cost","key":"cost","column":"cost","name":"费用","type":"DECIMAL"}]}],
                 "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
                    {"id":"amountInput","type":"Field","fieldId":"total"},{"id":"planInput","type":"Field","fieldId":"plan"},
                    {"id":"serialInput","type":"Field","fieldId":"serial"},{"id":"otherInput","type":"Field","fieldId":"other"}]},
                    {"id":"grid","type":"EntryTable","entityId":"lines","children":[{"id":"costInput","type":"Field","fieldId":"cost"}]}]}}
                """;
            designs.save(draft(source, null));
            designs.publish(new BillDesignForm(REPORT, 0, null));
            var options = new BillReferenceForm();
            options.setObjectKey(REPORT);
            options.setPublishedVersion(1);
            options.setFieldId("plan");
            for (String text : List.of("12.30", "12.3", "012.3")) {
                options.setFilterValue(text);
                assertEquals(id, bills.referenceOptions(options).getRecords().getFirst().id());
            }
            options.setFilterValue("12.31");
            assertEquals(0, bills.referenceOptions(options).getTotal());
            options.setFieldId("other");
            options.setFilterValue("0" + id);
            assertEquals(id, bills.referenceOptions(options).getRecords().getFirst().id());
            String selected = Long.toString(id);
            var command = new BillDraft(1L, date, Map.of("trip", selected, "serial", "0" + id, "other", selected),
                    Map.of("lines", List.of(Map.of("cost", "12.10"), Map.of("cost", "0.20"))));
            var stored = objects.read(REPORT, 1, objects.createDraft(REPORT, 1, command));
            assertEquals("12.30", stored.head().values().get("total"));
            assertEquals(selected, stored.head().values().get("serial"));
        });
    }

    @Test
    void missingCodeProviderDoesNotPreventReadingReferencesWithHyphenatedKeys() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var references = context.getBean(BillReferences.class);
            var model = json.readValue(REPORT_MODEL.replace(KEY, "sys.base.removed-order"), BillDefinitionForm.class);
            var record = new BillRecordVO(1L, 0, "1", LocalDate.of(2030, 2, 4), "A", Map.of("trip", "42"), Map.of());
            var history = references.history(model, List.of(record), 1L);
            var item = history.data("head", record.values()).references().get("trip").getFirst();
            assertEquals(42L, item.id());
            assertNull(item.name());
            assertTrue(item.properties().isEmpty());
            assertEquals("引用已失效", references.decorate(model, List.of(record), 1L).getFirst().labels().get("trip"));
        });
    }

    @Test
    void referencesUseTargetScopeAndSeparateCurrentPropertiesFromSavedValues() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var objects = context.getBean(BillObjectGateway.class);
            designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, 0, null));
            var id = bills.save(command(null, null, "交流", "2030-02-03"));
            var other = bills.save(command(null, null, "参会", "2030-02-04"));
            designs.save(draft(REPORT_MODEL, null));
            designs.publish(new BillDesignForm(REPORT, 0, null));
            var options = new BillReferenceForm();
            options.setObjectKey(REPORT);
            options.setPublishedVersion(1);
            options.setFieldId("plan");
            options.setFilterValue("2030-01");
            assertEquals(0, bills.referenceOptions(options).getTotal());
            options.setFilterValue("2030-02");
            options.setKeyword("交流");
            var item = bills.referenceOptions(options).getRecords().getFirst();
            assertEquals(id, item.id().toString());
            assertEquals(Map.of("field:start", "2030-02-01", "billStatus", "A"), item.properties());

            var date = LocalDate.of(2030, 2, 4);
            var values = new HashMap<String, Object>(Map.of("trip", id, "period", "2030-02", "others", List.of(other, id)));
            long report = objects.createDraft(REPORT, 1, new BillDraft(1L, date, values, Map.of()));
            var saved = objects.read(REPORT, 1, report);
            assertEquals("交流", saved.head().values().get("summary"));
            assertEquals("2030-02-01", saved.head().values().get("departure"));
            assertEquals(item.properties(), saved.head().references().get("trip").getFirst().properties());
            assertEquals(Long.parseLong(other), saved.head().references().get("others").getFirst().id());
            values.put("summary", null);
            values.put("departure", "2030-02-02");
            var adjusted = objects.read(REPORT, 1, objects.createDraft(REPORT, 1, new BillDraft(1L, date, values, Map.of())));
            assertNull(adjusted.head().values().get("summary"));
            assertEquals("2030-02-02", adjusted.head().values().get("departure"));

            options.setKeyword(null);
            options.setFilterValue(null);
            options.setScope("LIST");
            assertEquals(List.of(item), bills.referenceOptions(options).getRecords());
            bills.save(command(Long.valueOf(id), 0, "已调整", "2030-02-03"));
            var changed = designs.save(draft(MODEL.replace("行程计划", "新行程计划"), release.version()));
            designs.publish(new BillDesignForm(KEY, changed.version(), null));
            var list = new BillListForm();
            list.setObjectKey(REPORT);
            list.setPublishedVersion(1);
            var row = bills.listPage(list).getRecords().getFirst();
            assertEquals("已调整", row.labels().get("trip.name"));
            assertEquals("2030-02-01", row.labels().get("trip.field:start"));
            assertEquals("2030-02-01", row.labels().get("others." + other + ".field:start"));
            assertEquals("交流", objects.read(REPORT, 1, report).head().values().get("summary"));

            values.put("period", "2030-01");
            assertThrows(BizException.class, () -> objects.createDraft(REPORT, 1, new BillDraft(1L, date, values, Map.of())));
            when(user.isAdministrator()).thenReturn(false);
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:tripreport:listPage", "sys:base:tripreport:detail", "sys:base:tripreport:save"));
            assertThrows(BizException.class, () -> bills.referenceOptions(options));
            var masked = objects.read(REPORT, 1, report).head().references().get("trip").getFirst();
            assertEquals(Long.parseLong(id), masked.id());
            assertTrue(masked.properties().isEmpty());
            assertNull(masked.name());
            assertEquals("引用已失效", bills.listPage(list).getRecords().getFirst().labels().get("trip"));
        });
    }

    private BillDesignForm draft(String source, Integer version) {
        return new BillDesignForm(null, version, json.readValue(source, BillDefinitionForm.class));
    }

    private static BillSaveForm command(Long id, Integer version, String reason, String end) {
        return new BillSaveForm(KEY, 1, 1L, id, version, LocalDate.of(2030, 1, 1), Map.of("reason", reason, "start", "2030-02-01", "end", end), Map.of());
    }
    static class FailAfterWrite implements BillOperationPlugin {
        public String key() {
            return "fail";
        }

        public String name() {
            return "失败验证";
        }

        public List<String> events() {
            return List.of("save.afterWrite");
        }

        public List<Parameter> parameters() {
            return List.of();
        }

        public Map<String, Object> apply(Invocation invocation) {
            throw new IllegalStateException("模拟联动失败");
        }
    }
}
