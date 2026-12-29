package sm.domain.sys.base.billdesign.service;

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

import sm.domain.sys.base.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.base.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.base.billdesign.model.form.BillCommandForm;
import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.base.billdesign.model.form.BillDesignForm;
import sm.domain.sys.base.billdesign.model.form.BillListForm;
import sm.domain.sys.base.billdesign.model.form.BillSaveForm;
import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.system.exception.BizException;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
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
    private final DeleteObserver observer = new DeleteObserver();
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
        context.registerBean(BillDesignMapper.class, () -> mapper);
        context.registerBean(CurrentUserContext.class, () -> user);
        context.registerBean(UserAuthorizationAccessor.class, () -> grants);
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(JsonMapper.class, () -> json);
        context.registerBean(PlatformTransactionManager.class, () -> database.transaction.getTransactionManager());
        context.registerBean(FailAfterWrite.class, FailAfterWrite::new);
        context.registerBean(DeleteObserver.class, () -> observer);
        context.scan("sm.domain.sys.base.billdesign.service", "sm.domain.sys.base.billdesign.plugin");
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
            var descriptor = designs.describe(first);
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

    @Test
    void lockedDetailOnlyChecksExistingRowsOfSavedBills() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String model = MODEL.replace("\"type\":\"DATE\"}]}]", """
                    "type":"DATE"}]},{"id":"costs","key":"costs","name":"费用","tableName":"t_sys_triptest_cost","fields":[
                    {"id":"item","key":"item","column":"item","name":"项目","type":"TEXT"}]}]
                    """).replace("\"type\":\"Flex\",\"children\":[", """
                    "type":"Flex","children":[{"id":"entries","type":"EntryTable","entityId":"costs","children":[{"id":"itemInput","type":"Field","fieldId":"item"}]},
                    """);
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
