package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeOrgMapper;
import sm.domain.sys.base.datascope.model.DataScopeRuleSnapshot;
import sm.domain.sys.base.datascope.service.DataScopeConfigurationService;
import sm.domain.sys.base.datascope.service.DataScopeService;
import sm.domain.sys.base.datascope.service.RoleDataScopeParticipantImpl;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.contract.BillDefinition;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billdesign.contract.BillField;
import sm.domain.sys.development.billdesign.contract.BillMutation;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillWorkflowServices;
import sm.domain.sys.development.billdesign.contract.BillWriteback;
import sm.domain.sys.development.billdesign.contract.CodeBillOperations;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper;
import sm.domain.sys.development.billdesign.mapper.BillFieldAccessMapper;
import sm.domain.sys.development.billdesign.mapper.BillResourceMapper;
import sm.domain.sys.development.billdesign.model.form.BillApprovalForm;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.form.BillHistoryForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillTemplateForms;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.resource.AttachmentUploadPolicyProvider;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusinessCatalog;
import sm.system.workflow.WorkflowSubmission;
import sm.test.AttachmentFixture;
import sm.test.NumberingFixture;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 经真实事务代理验证草稿、发布指针、业务命令和失败回滚。隔离库中的跨事务样本显式清理，其他样本随事务回滚。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillPublicationPostgresTests {
    @EnableTransactionManagement
    static class Transactions {
    }
    private static final String KEY = "sys.base.triptest";
    private static final String EVOLVING = """
            {"objectKey":"sys.base.triptest","name":"出差申请","operations":["save","submit"],"listFields":["reason"],"plugins":[],
             "entities":[{"id":"head","key":"head","name":"基本信息","tableName":"t_sys_triptest","fields":[
                {"id":"reason","key":"reason","column":"reason","name":"事由","type":"TEXT","maxLength":100,"required":true},
                {"id":"start","key":"start","column":"start_date","name":"开始","type":"DATE"},
                {"id":"end","key":"end","column":"end_date","name":"结束","type":"DATE"},
                {"id":"amount","key":"amount","column":"amount","name":"费用","type":"DECIMAL","precision":8,"scale":2},
                {"id":"channel","key":"channel","column":"channel","name":"来源","type":"TEXT","required":false}]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
                {"id":"reasonInput","type":"Field","fieldId":"reason"},{"id":"startInput","type":"Field","fieldId":"start"},
                {"id":"endInput","type":"Field","fieldId":"end"},{"id":"amountInput","type":"Field","fieldId":"amount"},
                {"id":"channelInput","type":"Field","fieldId":"channel"}]}]}}
            """;
    private static final String REQUIRED_CHANNEL = EVOLVING.replace("\"required\":false", "\"required\":true");
    private static final Fill CHANNEL = new Fill("channel", "FIXED", "外勤补录", List.of());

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
    private final BillMutationListener mutations = mock(BillMutationListener.class);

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
    private RoleDataScopeMapper scopeRules;
    private RoleDataScopeOrgMapper scopeOrganizations;
    private BillDesignService designs;
    private BillRuntimeService bills;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setup() throws Exception {
        database = new PostgresWriteFixture(AttachmentMapper.class, BizAttachmentMapper.class, NumberReferenceMapper.class, NumberRuleMapper.class, NumberRuleSegmentMapper.class, OrgMapper.class,
                BillResourceMapper.class, BillDesignMapper.class, BillExecutionMapper.class, BillFieldAccessMapper.class, RoleDataScopeMapper.class, RoleDataScopeOrgMapper.class);
        var session = database.session("mapper/sys/base/attachment/AttachmentMapper.xml", "mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/numberrule/NumberRuleMapper.xml",
                "mapper/sys/base/datascope/RoleDataScopeMapper.xml");
        scopeRules = session.getMapper(RoleDataScopeMapper.class);
        scopeOrganizations = session.getMapper(RoleDataScopeOrgMapper.class);
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenReturn(1L);
        GlobalConfigUtils.getGlobalConfig(session.getConfiguration()).setMetaObjectHandler(new BaseEntityAuditMetaObjectHandler(operator));
        var mapper = session.getMapper(BillDesignMapper.class);
        jdbc = database.jdbc;
        when(user.getUserId()).thenReturn(1L);
        when(user.getOrgId()).thenReturn(1L);
        when(user.isAdministrator()).thenReturn(true);
        context.register(Transactions.class);
        NumberingFixture.register(context, session);
        AttachmentFixture.register(context, session, operator);
        doReturn(Order.class).when(codeProvider).type();
        context.registerBean(CodeBillOperations.class, () -> codeProvider);
        context.registerBean(BillMutationListener.class, () -> mutations);
        context.registerBean(BillResourceMapper.class, () -> session.getMapper(BillResourceMapper.class));
        context.registerBean(AttachmentUploadPolicyProvider.class, () -> mock(AttachmentUploadPolicyProvider.class));
        context.register(BusinessResourceRegistry.class);
        context.registerBean(UserDataScopeReader.class, () -> (userId, orgId, resource, action) -> new DataScope(false, true, java.util.Set.of(), userId));
        context.registerBean(BillExecutionMapper.class, () -> session.getMapper(BillExecutionMapper.class));
        context.registerBean(BillFieldAccessMapper.class, () -> session.getMapper(BillFieldAccessMapper.class));
        context.registerBean(BillDesignMapper.class, () -> mapper);
        context.registerBean(CurrentUserContext.class, () -> user);
        context.registerBean(UserAuthorizationAccessor.class, () -> grants);
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(JsonMapper.class, () -> json);
        context.registerBean(PlatformTransactionManager.class, () -> database.transaction.getTransactionManager());
        context.registerBean(FailAfterWrite.class, FailAfterWrite::new);
        context.registerBean(DeleteObserver.class, () -> observer);
        context.registerBean(SolutionOwnership.class, () -> mock(SolutionOwnership.class));
        context.registerBean(WorkspaceGrouping.class, () -> mock(WorkspaceGrouping.class));
        context.scan("sm.domain.sys.development.formula.service", "sm.domain.sys.development.billdesign.service", "sm.domain.sys.development.billdesign.plugin");
        context.refresh();
        designs = context.getBean(BillDesignService.class);
        bills = context.getBean(BillRuntimeService.class);
    }

    @Test
    void historyRestoresOnlyChosenDisplayValuesAndDoesNotPublishOrChangePhysicalBindings() {
        var history = context.getBean(BillHistoryService.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String first = MODEL.replace("\"id\":\"panel\"", "\"id\":\"panel\",\"gap\":8");
            var initial = designs.save(draft(first, null));
            assertTrue(history.history(KEY).releases().isEmpty());
            var one = designs.publish(new BillDesignForm(KEY, initial.version(), null));
            String next = first.replace("\"gap\":8", "\"gap\":16").replace("事由", "出差说明").replace("\"maxLength\":255", "\"maxLength\":300");
            var changed = designs.save(draft(next, one.version()));
            var two = designs.publish(new BillDesignForm(KEY, changed.version(), null));
            var local = designs.save(draft(next.replace("出差说明", "本地说明").replace("行程计划", "本地行程"), two.version()));
            var preview = history.preview(new BillHistoryForm.Preview(KEY, 1));
            assertEquals(one.definition(), preview.definition());
            assertEquals(local.version(), preview.version());
            assertTrue(preview.changes().stream().anyMatch(item -> item.path().equals("entities[head].fields[reason].name") && item.action().equals("CONFLICT")));
            assertTrue(preview.physical().stream().noneMatch(item -> item.drift()));
            var column = preview.physical().stream().filter(item -> "reason".equals(item.column())).findFirst().orElseThrow();
            assertEquals("character varying(300) NOT NULL", column.actual());
            assertEquals("character varying(255) NOT NULL", column.candidate());
            var selection = new BillHistoryForm(KEY, local.version(), 2, 1, List.of("layout[panel].gap"));
            var candidate = history.candidate(selection);
            assertEquals(8, candidate.definition().layout().children().getFirst().gap());
            assertEquals(local, designs.detail(new BillDesignForm(KEY, null, null)));
            assertTrue(history.history(KEY).restoredFrom().isEmpty());
            var restored = history.restore(selection);
            assertEquals(local.version() + 1, restored.version());
            assertEquals(candidate.definition(), restored.definition());
            assertEquals(two.definition(), restored.installed());
            assertEquals(2, restored.publishedVersion());
            assertEquals("本地行程", restored.name());
            assertEquals("本地说明", restored.definition().entities().getFirst().fields().getFirst().name());
            assertEquals(List.of(1), history.history(KEY).restoredFrom());
            var three = designs.publish(new BillDesignForm(KEY, restored.version(), null));
            assertEquals(3, three.publishedVersion());
            var latest = history.history(KEY);
            assertEquals(3, latest.releases().size());
            assertTrue(latest.restoredFrom().isEmpty());
            assertEquals(List.of(1), latest.releases().getFirst().restoredFrom());
            assertTrue(latest.releases().stream().allMatch(item -> item.publisher() != null && item.publishedAt() != null));
            assertEquals(two.definition(), history.preview(new BillHistoryForm.Preview(KEY, 2)).definition());
            jdbc.execute("ALTER TABLE public.t_sys_triptest ADD COLUMN extra integer GENERATED ALWAYS AS (1) STORED");
            assertTrue(history.physical(KEY, three.version(), null).stream().anyMatch(item -> "extra".equals(item.column()) && item.drift()));
            assertThrows(BizException.class, () -> history.restore(selection));
        });
    }

    @Test
    void historyOfMasterDataPreservesTreeConstraintsAndReportsUnownedDraftTablesOnlyAsOccupied() {
        var history = context.getBean(BillHistoryService.class);
        String key = "sys.base.historycity";
        String source = """
                {"objectKey":"sys.base.historycity","name":"历史城市",
                 "entities":[{"id":"header","key":"head","name":"城市","tableName":"t_sys_historycity","fields":[
                 {"id":"title","key":"name","column":"name","name":"名称","type":"TEXT","maxLength":100,"required":true}]}],
                 "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
                 {"id":"titleInput","type":"Field","fieldId":"title"}]}]},
                 "operations":["save","enable","disable"],"listFields":["title"],"plugins":[],
                 "masterData":{"structure":"TREE","scope":"ORGANIZATION","lookupFields":[]}}
                """;
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var initial = designs.save(draft(source, null));
            var one = designs.publish(new BillDesignForm(key, initial.version(), null));
            var updated = designs.save(draft(source.replace("历史城市", "所属城市"), one.version()));
            var two = designs.publish(new BillDesignForm(key, updated.version(), null));
            jdbc.update("""
                    INSERT INTO t_sys_app_solution_member(kind,resource_key,lineage,local_version,digest)
                    VALUES('BILL',?,'history-sample',2,'history-digest')
                    """, key);
            assertTrue(history.history(key).releases().stream().allMatch(item -> item.source().equals("设计发布")));
            jdbc.update("""
                    INSERT INTO t_sys_app_solution_run(request_id,number,lineage,name,application,release,digest,plan_id,status,message,items,create_user)
                    VALUES('history-install','historyApp','history-sample','测试应用','sys.base','1.0.0','history-digest','history-plan','SUCCESS','已安装','[]',1)
                    """);
            jdbc.update("INSERT INTO t_sys_app_solution_install(number,lineage,request_id) VALUES('historyApp','history-sample','history-install')");
            assertTrue(history.history(key).releases().stream().allMatch(item -> item.source().equals("方案托管")));
            assertTrue(history.physical(key, two.version(), 1).stream().noneMatch(item -> item.drift()));
            var restored = history.restore(new BillHistoryForm(key, two.version(), 2, 1, List.of("name")));
            assertEquals("历史城市", restored.name());
            assertEquals(two.definition().masterData(), restored.definition().masterData());
            assertEquals("方案托管", history.history(key).releases().getFirst().source());
            var unowned = designs.save(draft(source.replace("t_sys_historycity", "t_sys_user"), restored.version()));
            var physical = history.physical(key, unowned.version(), null);
            assertTrue(physical.stream().anyMatch(item -> "public.t_sys_user".equals(item.tableName()) && "TABLE".equals(item.kind()) && item.drift()));
            assertTrue(physical.stream().noneMatch(item -> "password".equals(item.column())));
        });
    }

    private static MockedStatic<StpUtil> evolutionPermissions() {
        var grants = mockStatic(StpUtil.class);
        grants.when(() -> StpUtil.hasPermission(BillDesignPermission.BACKFILL)).thenReturn(true);
        grants.when(() -> StpUtil.hasPermission(BillDesignPermission.SAMPLES)).thenReturn(true);
        return grants;
    }

    private BillDesignForm stageEvolution(String target, List<Fill> fills) {
        var initial = designs.save(draft(EVOLVING, null));
        var released = designs.publish(new BillDesignForm(KEY, initial.version(), null));
        jdbc.update("""
                INSERT INTO public.t_sys_triptest (id, number, org_id, biz_date, reason, start_date, end_date, amount, channel, create_time, update_time, create_user, update_user)
                VALUES (101, 'EVO-01', 1, '2030-01-01', '考察', '2030-01-03', '2030-01-05', 123456.78, NULL, now(), now(), 1, 1),
                       (102, 'EVO-02', 1, '2030-01-01', '签约', '2030-01-04', '2030-01-07', 0.50, '线下', now(), now(), 1, 1)
                """);
        var definition = json.readValue(target, BillDefinitionForm.class);
        var changed = designs.save(new BillDesignForm(KEY, released.version(), definition, null, fills, null, null));
        assertEquals(fills, changed.fills());
        return new BillDesignForm(KEY, changed.version(), null);
    }

    private static BillDesignForm confirmed(BillDesignForm draft, BillEvolution evolution) {
        return new BillDesignForm(KEY, draft.version(), null, null, null, evolution.fingerprint(), UUID.randomUUID().toString());
    }

    @Test
    void appliesAllThreeFillSourcesWithRenamesAndLosslessWideningExactlyOnce() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                String target = REQUIRED_CHANNEL.replace("t_sys_triptest", "t_sys_trip_new")
                        .replace("\"column\":\"reason\"", "\"column\":\"purpose\"").replace("\"maxLength\":100", "\"maxLength\":150")
                        .replace("\"precision\":8,\"scale\":2", "\"precision\":10,\"scale\":3")
                        .replace("\"fields\":[", """
                                "fields":[
                                {"id":"summary","key":"summary","column":"summary","name":"摘要","type":"TEXT","required":true},
                                {"id":"days","key":"days","column":"days","name":"天数","type":"INTEGER","required":true},
                                """)
                        .replace("{\"id\":\"reasonInput\"", """
                                {"id":"summaryInput","type":"Field","fieldId":"summary"},
                                {"id":"daysInput","type":"Field","fieldId":"days"},
                                {"id":"reasonInput"
                                """);
                var request = stageEvolution(target, List.of(CHANNEL, new Fill("summary", "FIELD", null, List.of("reason")),
                        new Fill("days", "FORMULA", "daysBetween.v1", List.of("start", "end"))));
                var plan = designs.evolution(request);
                assertTrue(plan.issues().isEmpty(), () -> plan.issues().toString());
                assertTrue(plan.requiresConfirmation());
                var steps = plan.steps().stream().map(BillEvolution.Step::kind).toList();
                assertTrue(steps.containsAll(Set.of("RENAME_TABLE", "RENAME_COLUMN", "WIDEN", "ADD_COLUMN", "BACKFILL", "REQUIRED")));
                var fills = plan.steps().stream().filter(step -> "BACKFILL".equals(step.kind())).toList();
                assertEquals(5, fills.stream().mapToInt(BillEvolution.Step::affected).sum());
                assertEquals(5, fills.stream().mapToInt(BillEvolution.Step::passed).sum());
                assertTrue(fills.stream().anyMatch(step -> step.samples().contains("EVO-01")));
                assertNull(jdbc.queryForObject("SELECT channel FROM public.t_sys_triptest WHERE id=101", String.class));
                assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_trip_new')::text", String.class));
                var publish = confirmed(request, plan);
                var applied = designs.publish(publish);
                assertEquals(2, applied.publishedVersion());
                assertTrue(applied.fills().isEmpty());
                assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_triptest')::text", String.class));
                assertEquals(List.of("考察:考察:2:外勤补录:123456.780", "签约:签约:3:线下:0.500"), jdbc.queryForList("""
                        SELECT concat_ws(':',purpose,summary,days,channel,amount) FROM public.t_sys_trip_new ORDER BY id
                        """, String.class));
                assertTrue(context.getBean(BillHistoryService.class).physical(KEY, applied.version(), null).stream().noneMatch(item -> item.drift()));
                var receipt = designs.receipt(publish);
                assertEquals("COMMITTED", receipt.status());
                assertEquals(1, receipt.previousVersion());
                assertEquals(2, receipt.publishedVersion());
                assertTrue(receipt.evolution().steps().stream().allMatch(step -> step.samples().isEmpty()));
                assertFalse(json.writeValueAsString(receipt).contains(CHANNEL.value()));
                assertEquals(applied.version(), designs.publish(publish).version());
                assertEquals(List.of(1, 1), jdbc.queryForList("SELECT version FROM public.t_sys_trip_new ORDER BY id", Integer.class));
                assertEquals(1, designs.receipts(request).stream().filter(item -> publish.requestId().equals(item.requestId())).count());
                assertEquals(2, context.getBean(BillHistoryService.class).history(KEY).releases().size());
            });
        }
    }

    @Test
    void stalePlanRejectsAnEqualNumberOfDifferentDraftsAndRecordsNoWrite() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL, List.of(CHANNEL));
                var plan = designs.evolution(request);
                assertTrue(plan.issues().isEmpty(), () -> plan.issues().toString());
                var publish = confirmed(request, plan);
                jdbc.update("UPDATE public.t_sys_triptest SET channel=CASE id WHEN 101 THEN '其他' ELSE NULL END, version=version+1");
                var fresh = designs.evolution(request);
                assertFalse(plan.fingerprint().equals(fresh.fingerprint()));
                assertThrows(BizException.class, () -> designs.publish(publish));
                assertEquals(1, designs.detail(request).publishedVersion());
                assertNull(jdbc.queryForObject("SELECT channel FROM public.t_sys_triptest WHERE id=102", String.class));
                assertEquals("REJECTED", designs.receipt(publish).status());
            });
        }
    }

    @Test
    void preventsPartialMigrationAboveTheCellBudgetAndChecksAllRowsAtItsLimit() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL, List.of(CHANNEL));
                jdbc.update("""
                        INSERT INTO t_sys_triptest(id,number,org_id,biz_date,reason,create_time,update_time,create_user,update_user)
                        SELECT item,'BUDGET-'||item,1,'2030-01-01','出差',now(),now(),1,1 FROM generate_series(1001,1500) item
                        """);
                var over = designs.evolution(request);
                assertTrue(over.issues().stream().anyMatch(issue -> issue.contains("500")));
                assertEquals(501, jdbc.queryForObject("SELECT count(*) FROM t_sys_triptest WHERE channel IS NULL", Integer.class));
                jdbc.update("UPDATE t_sys_triptest SET org_id=2 WHERE id=1500");
                jdbc.update("UPDATE t_sys_triptest SET channel='已补录' WHERE id=1499");
                assertTrue(designs.evolution(request).issues().stream().anyMatch(issue -> issue.contains("范围之外")));
                jdbc.update("UPDATE t_sys_triptest SET org_id=1 WHERE id=1500");
                var plan = designs.evolution(request);
                assertEquals(List.of(), plan.issues());
                designs.publish(confirmed(request, plan));
                assertEquals(500, jdbc.queryForObject("SELECT count(*) FROM t_sys_triptest WHERE channel='外勤补录' AND version=1", Integer.class));
                assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM t_sys_triptest WHERE version=0", Integer.class));
            });
        }
    }

    @Test
    void triggerAddedAfterPreflightStopsEvenAnOtherwiseUnchangedFill() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL, List.of(CHANNEL));
                var publish = confirmed(request, designs.evolution(request));
                jdbc.execute("CREATE TRIGGER custom_write BEFORE UPDATE ON t_sys_triptest FOR EACH ROW EXECUTE FUNCTION pg_catalog.suppress_redundant_updates_trigger()");
                var rejected = assertThrows(BizException.class, () -> designs.publish(publish));
                assertTrue(rejected.getMsg().contains("触发器"));
                assertNull(jdbc.queryForObject("SELECT channel FROM t_sys_triptest WHERE id=101", String.class));
                assertEquals("REJECTED", designs.receipt(publish).status());
            });
        }
    }

    @Test
    void textBackfillsFollowBusinessBlankSemanticsRegardlessOfDatabaseLocale() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL, List.of(CHANNEL));
                // 分隔符和全角空格是业务空值。不间断空格有实际内容，不能被数据库环境的空白分类误覆盖。
                jdbc.update("UPDATE t_sys_triptest SET channel=CASE id WHEN 101 THEN chr(28)||chr(12288) ELSE chr(160)||chr(8239) END");
                var plan = designs.evolution(request);
                assertEquals(List.of(), plan.issues());
                designs.publish(confirmed(request, plan));
                assertEquals("外勤补录", jdbc.queryForObject("SELECT channel FROM t_sys_triptest WHERE id=101", String.class));
                assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_triptest WHERE id=102 AND channel=chr(160)||chr(8239) AND version=0", Integer.class));
            });
        }
    }

    @Test
    void submittedRowsBlockTheEntireFillAndSamplesNeedSeparatePermission() {
        try (var permissions = evolutionPermissions()) {
            permissions.when(() -> StpUtil.hasPermission(BillDesignPermission.SAMPLES)).thenReturn(false);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL, List.of(CHANNEL));
                jdbc.update("UPDATE public.t_sys_triptest SET channel=NULL,bill_status='B' WHERE id=102");
                var plan = designs.evolution(request);
                assertTrue(plan.issues().stream().anyMatch(issue -> issue.contains("已提交")), () -> plan.issues().toString());
                assertFalse(json.writeValueAsString(plan).contains("EVO-"));
                var publish = confirmed(request, plan);
                assertThrows(BizException.class, () -> designs.publish(publish));
                assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM public.t_sys_triptest WHERE channel IS NULL AND version=0", Integer.class));
                assertEquals(1, designs.detail(request).publishedVersion());
            });
        }
    }

    @Test
    void increasingScaleCannotReduceIntegerCapacityAndDecreasingScaleCannotRoundExistingAmounts() {
        try (var permissions = evolutionPermissions()) {
            for (String precision : List.of("\"precision\":8,\"scale\":3", "\"precision\":10,\"scale\":1")) {
                database.transaction.executeWithoutResult(status -> {
                    status.setRollbackOnly();
                    var request = stageEvolution(EVOLVING.replace("\"precision\":8,\"scale\":2", precision), List.of());
                    var invalid = assertThrows(BizException.class, () -> designs.evolution(request));
                    assertTrue(invalid.getMsg().contains("金额"), invalid::getMsg);
                    assertEquals(new BigDecimal("123456.78"), jdbc.queryForObject("SELECT amount FROM public.t_sys_triptest WHERE id=101", BigDecimal.class));
                });
            }
        }
    }

    @Test
    void failureWritingTheReleaseRollsBackRenamesBackfillAndThePublishedPointer() {
        var tx = context.getBean(BillDesignTxService.class);
        var isolated = new TransactionTemplate(database.transaction.getTransactionManager());
        isolated.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL.replace("t_sys_triptest", "t_sys_trip_new"), List.of(CHANNEL));
                var publish = confirmed(request, designs.evolution(request));
                // 在回填与 DDL 已执行、即将登记版本时制造真实的数据库异常。保存点用于将测试样本和失败回执留在外层事务中。
                jdbc.execute("ALTER TABLE t_sys_bill_release ADD CONSTRAINT fail_test_release CHECK (published_version < 2) NOT VALID");
                var attempt = new BillDesignTxService.Attempt();
                var failure = assertThrows(DataIntegrityViolationException.class,
                        () -> isolated.executeWithoutResult(inner -> tx.publish(publish, attempt)));
                assertTrue(failure.getMessage().contains("fail_test_release"), failure::getMessage);
                assertNull(designs.receipt(publish));
                tx.failure(publish, attempt, "版本登记失败");
                var receipt = designs.receipt(publish);
                assertEquals("ROLLED_BACK", receipt.status());
                assertEquals(1, receipt.publishedVersion());
                assertEquals(1, jdbc.queryForObject("SELECT published_version FROM t_sys_bill_design WHERE object_key=?", Integer.class, KEY));
                assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_trip_new')::text", String.class));
                assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM public.t_sys_triptest WHERE id=101 AND channel IS NULL AND version=0", Integer.class));
                assertEquals(List.of(CHANNEL), designs.detail(request).fills());
                assertThrows(BizException.class, () -> designs.publish(publish));
                assertEquals(receipt, designs.receipt(publish));
            });
        }
    }

    @Test
    void losingTheBackfillPermissionAfterPreflightPreventsAllWrites() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL, List.of(CHANNEL));
                var publish = confirmed(request, designs.evolution(request));
                permissions.when(() -> StpUtil.hasPermission(BillDesignPermission.BACKFILL)).thenReturn(false);
                permissions.when(() -> StpUtil.checkPermission(BillDesignPermission.BACKFILL)).thenThrow(NotPermissionException.class);
                assertThrows(NotPermissionException.class, () -> designs.publish(publish));
                assertEquals("REJECTED", designs.receipt(publish).status());
                assertEquals(1, designs.detail(request).publishedVersion());
                assertNull(jdbc.queryForObject("SELECT channel FROM public.t_sys_triptest WHERE id=101", String.class));
                assertFalse(json.writeValueAsString(designs.receipt(publish)).contains(CHANNEL.value()));
            });
        }
    }

    private void insertTripHead() {
        jdbc.update("""
                INSERT INTO public.t_sys_triptest(id,number,org_id,biz_date,reason,create_time,update_time,create_user,update_user)
                VALUES (101,'EVO-01',1,'2030-01-01','考察',now(),now(),1,1)
                """);
    }

    @Test
    void fillsEachEntryFromItsOwnRowWithoutChangingKeysOrderOrIncrementingTheHeadTwice() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                String source = withEntries(MODEL);
                var initial = designs.save(draft(source, null));
                var installed = designs.publish(new BillDesignForm(KEY, initial.version(), null));
                insertTripHead();
                // 刻意让行号顺序与主键顺序相反，避免按数组序号把备注回填到另一条明细。
                jdbc.update("""
                        INSERT INTO public.t_sys_triptest_cost(id,parent_id,sort,item,create_time,update_time,create_user,update_user)
                        VALUES(201,101,2,'住宿',now(),now(),1,1),(202,101,1,'车票',now(),now(),1,1)
                        """);
                String target = source.replace("t_sys_triptest", "t_sys_trip_new")
                        .replace("{\"id\":\"item\",", """
                                {"id":"memo","key":"memo","column":"memo","name":"备注","type":"TEXT","required":true},
                                {"id":"item",
                                """)
                        .replace("{\"id\":\"itemInput\",", """
                                {"id":"memoInput","type":"Field","fieldId":"memo"},
                                {"id":"itemInput",
                                """);
                var unconfigured = designs.save(draft(target, installed.version()));
                var incomplete = designs.evolution(new BillDesignForm(KEY, unconfigured.version(), null));
                assertTrue(incomplete.issues().stream().anyMatch(issue -> issue.contains("备注") && issue.contains("回填")), () -> incomplete.issues().toString());
                var fills = List.of(new Fill("memo", "FIELD", null, List.of("item")));
                var changed = designs.save(new BillDesignForm(KEY, unconfigured.version(), unconfigured.definition(), null, fills, null, null));
                var request = new BillDesignForm(KEY, changed.version(), null);
                var plan = designs.evolution(request);
                assertTrue(plan.issues().isEmpty(), () -> plan.issues().toString());
                var fill = plan.steps().stream().filter(item -> "BACKFILL".equals(item.kind())).findFirst().orElseThrow();
                assertEquals("costs", fill.sectionId());
                assertEquals(2, fill.affected());
                assertEquals(2, fill.passed());
                var applied = designs.publish(confirmed(request, plan));
                assertEquals(1, jdbc.queryForObject("SELECT version FROM public.t_sys_trip_new WHERE id=101", Integer.class));
                assertEquals(List.of("202:101:1:车票:车票", "201:101:2:住宿:住宿"), jdbc.queryForList("""
                        SELECT concat_ws(':',id,parent_id,sort,item,memo) FROM public.t_sys_trip_new_cost ORDER BY sort
                        """, String.class));
                assertTrue(context.getBean(BillHistoryService.class).physical(KEY, applied.version(), null).stream().noneMatch(item -> item.drift()));
            });
        }
    }

    @Test
    void renamesTheReferenceTableAlongsideItsOwnerWithoutRecreatingItsCatalogRecordOrRows() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                String source = multiReferenceModel();
                var initial = designs.save(draft(source, null));
                var installed = designs.publish(new BillDesignForm(KEY, initial.version(), null));
                insertTripHead();
                jdbc.update("INSERT INTO public.t_sys_triptest_refs(owner_id,field_id,target_id,sort) VALUES(101,'start',1,1),(101,'end',1,1)");
                var owner = jdbc.queryForObject("SELECT id FROM t_sys_feature_data_object WHERE object_name='t_sys_triptest_refs'", Long.class);
                var updated = designs.save(draft(source.replace("t_sys_triptest", "t_sys_trip_new"), installed.version()));
                var request = new BillDesignForm(KEY, updated.version(), null);
                var applied = designs.publish(confirmed(request, designs.evolution(request)));
                assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_triptest_refs')::text", String.class));
                assertEquals(owner, jdbc.queryForObject("SELECT id FROM t_sys_feature_data_object WHERE object_name='t_sys_trip_new_refs' AND object_role='RELATION'", Long.class));
                assertEquals(List.of("end", "start"), jdbc.queryForList("SELECT field_id FROM public.t_sys_trip_new_refs WHERE owner_id=101 AND sort=1 AND target_id=1 ORDER BY field_id", String.class));
                assertTrue(context.getBean(BillHistoryService.class).physical(KEY, applied.version(), null).stream().noneMatch(item -> item.drift()));
                jdbc.update("DELETE FROM public.t_sys_trip_new WHERE id=101");
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM public.t_sys_trip_new_refs", Integer.class));
            });
        }
    }

    @Test
    void renamingARegisteredTableRequiresTheOriginalOwnerAndRelationRoleEvenAtPreflight() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                String source = multiReferenceModel();
                var initial = designs.save(draft(source, null));
                var installed = designs.publish(new BillDesignForm(KEY, initial.version(), null));
                var updated = designs.save(draft(source.replace("t_sys_triptest", "t_sys_trip_new"), installed.version()));
                var request = new BillDesignForm(KEY, updated.version(), null);
                var publish = confirmed(request, designs.evolution(request));
                assertEquals(1, jdbc.update("UPDATE t_sys_feature_data_object SET object_role='DETAIL' WHERE object_name='t_sys_triptest_refs'"));
                var invalidRole = assertThrows(BizException.class, () -> designs.evolution(request));
                assertTrue(invalidRole.getMsg().contains("t_sys_triptest_refs"), invalidRole::getMsg);
                assertEquals(1, jdbc.update("DELETE FROM t_sys_feature_data_object WHERE object_name='t_sys_triptest_refs'"));
                assertThrows(BizException.class, () -> designs.evolution(request));
                assertThrows(BizException.class, () -> designs.publish(publish));
                assertEquals("REJECTED", designs.receipt(publish).status());
                assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_trip_new')::text", String.class));
                assertEquals(1, designs.detail(request).publishedVersion());
            });
        }
    }

    @Test
    void aViewAddedToTheAuxiliaryTableAfterPreflightBlocksRenameBeforeAnyDdl() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                String source = multiReferenceModel();
                var initial = designs.save(draft(source, null));
                var installed = designs.publish(new BillDesignForm(KEY, initial.version(), null));
                var updated = designs.save(draft(source.replace("t_sys_triptest", "t_sys_trip_new"), installed.version()));
                var request = new BillDesignForm(KEY, updated.version(), null);
                var publish = confirmed(request, designs.evolution(request));
                jdbc.execute("CREATE VIEW public.v_sys_triptest_dependencies AS SELECT target_id FROM public.t_sys_triptest_refs");
                var failure = assertThrows(BizException.class, () -> designs.publish(publish));
                assertTrue(failure.getMsg().contains("外部依赖"), failure::getMsg);
                assertEquals("REJECTED", designs.receipt(publish).status());
                assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_trip_new')::text", String.class));
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM public.v_sys_triptest_dependencies", Integer.class));
                assertEquals(1, designs.detail(request).publishedVersion());
            });
        }
    }

    @Test
    void adoptingAnOlderTitleLeavesThePendingRequiredFieldAndItsFillOnTheDraft() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var current = designs.publish(stageEvolution(EVOLVING.replace("出差申请", "出差登记"), List.of()));
                var target = json.readValue(REQUIRED_CHANNEL.replace("出差申请", "出差登记"), BillDefinitionForm.class);
                var saved = designs.save(new BillDesignForm(KEY, current.version(), target, null, List.of(CHANNEL), null, null));
                var history = context.getBean(BillHistoryService.class);
                var selection = new BillHistoryForm(KEY, saved.version(), 2, 1, List.of("name"));
                var preview = history.candidate(selection);
                assertEquals(List.of(CHANNEL), preview.fills());
                var restored = history.restore(selection);
                assertEquals("出差申请", restored.name());
                assertEquals(preview.definition(), restored.definition());
                assertEquals(List.of(CHANNEL), restored.fills());
                var plan = designs.evolution(new BillDesignForm(KEY, restored.version(), null));
                assertTrue(plan.issues().isEmpty());
                assertTrue(plan.steps().stream().anyMatch(step -> "BACKFILL".equals(step.kind()) && "channel".equals(step.fieldId()) && step.passed() == 1));
                assertNull(jdbc.queryForObject("SELECT channel FROM public.t_sys_triptest WHERE id=101", String.class));
            });
        }
    }

    @Test
    void draftEditedAfterPreflightReturnsARejectionReceiptAndKeepsTheNewerDraft() {
        try (var permissions = evolutionPermissions()) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var request = stageEvolution(REQUIRED_CHANNEL, List.of(CHANNEL));
                var publish = confirmed(request, designs.evolution(request));
                var changed = designs.save(draft(REQUIRED_CHANNEL.replace("出差申请", "新的编辑内容"), request.version()));
                assertThrows(BizException.class, () -> designs.publish(publish));
                var rejected = designs.receipt(publish);
                assertEquals("REJECTED", rejected.status());
                assertEquals(1, rejected.previousVersion());
                assertEquals(1, rejected.publishedVersion());
                assertThrows(BizException.class, () -> designs.publish(publish));
                assertEquals(rejected, designs.receipt(publish));
                assertEquals(changed, designs.detail(request));
                assertNull(jdbc.queryForObject("SELECT channel FROM public.t_sys_triptest WHERE id=101", String.class));
            });
        }
    }

    @AfterEach
    void close() {
        context.close();
    }

    @Test
    void templatesPinCopiesAndAdvanceTheBaselineOnlyWhenTheMergedDraftIsPublished() {
        var templates = context.getBean(BillTemplateService.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var original = designs.save(draft(MODEL, null));
            var publication = designs.publish(new BillDesignForm(KEY, original.version(), null));
            templates.publish(new BillTemplateForms.Publish("trip_tpl", null, "行程模板", "验证复制和合并", "APPLICATION", KEY, 1));
            var source = new BillTemplateForms.Source("trip_tpl", null, 1);
            String target = "sys.base.tripcopy";
            templates.copy(new BillTemplateForms.Copy(source, target, "差旅申请", Map.of("head", "t_sys_tripcopy"), null));
            assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_tripcopy')", String.class));
            var copy = designs.detail(new BillDesignForm(target, null, null));
            var first = templates.review(new BillTemplateForms.Update(target, copy.version(), null, null, null));
            assertEquals(1, first.pending());
            assertNull(first.adopted());
            var local = designs.publish(new BillDesignForm(target, copy.version(), null));
            var changed = designs.save(draft(withEntries(MODEL).replace("行程计划", "新版标题").replace("事由", "出差事由"), publication.version()));
            designs.publish(new BillDesignForm(KEY, changed.version(), null));
            templates.publish(new BillTemplateForms.Publish("trip_tpl", 0, "行程模板", "验证更新", "APPLICATION", KEY, 2));
            assertEquals("行程计划", templates.preview(source).definition().name());
            var review = templates.review(new BillTemplateForms.Update(target, local.version(), null, null, null));
            assertEquals(1, review.adopted());
            assertEquals(2, review.revision());
            assertTrue(review.changes().stream().anyMatch(item -> "name".equals(item.path()) && "CONFLICT".equals(item.action())));
            assertEquals("t_sys_tripcopy_costs", review.newTables().getFirst().tableName());
            templates.apply(new BillTemplateForms.Update(target, local.version(), 2, Map.of("name", "LOCAL"), Map.of("costs", "t_sys_tripcopy_detail")));
            var merged = designs.detail(new BillDesignForm(target, null, null));
            assertEquals("差旅申请", merged.name());
            assertEquals("t_sys_tripcopy", merged.definition().entities().getFirst().tableName());
            assertEquals("t_sys_tripcopy_detail", merged.definition().entities().getLast().tableName());
            assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_tripcopy_detail')::text", String.class));
            assertEquals("出差事由", merged.definition().entities().getFirst().fields().getFirst().name());
            assertEquals("事由", merged.installed().entities().getFirst().fields().getFirst().name());
            var staged = templates.review(new BillTemplateForms.Update(target, merged.version(), null, null, null));
            assertEquals(1, staged.adopted());
            assertEquals(2, staged.pending());
            var accepted = designs.publish(new BillDesignForm(target, merged.version(), null));
            assertEquals("t_sys_tripcopy_detail", jdbc.queryForObject("SELECT to_regclass('public.t_sys_tripcopy_detail')::text", String.class));
            assertEquals(2, templates.review(new BillTemplateForms.Update(target, accepted.version(), null, null, null)).adopted());
            var history = context.getBean(BillHistoryService.class);
            var restored = history.restore(new BillHistoryForm(target, accepted.version(), 2, 1, List.of("entities[head].fields[reason].name")));
            assertEquals("事由", restored.definition().entities().getFirst().fields().getFirst().name());
            assertEquals(accepted.definition().entities().getLast(), restored.definition().entities().getLast());
            assertEquals(2, templates.review(new BillTemplateForms.Update(target, restored.version(), null, null, null)).adopted());
            assertEquals("业务模板", history.history(target).releases().getLast().source());
            templates.status(new BillTemplateForms.Status("trip_tpl", 1, false));
            var row = templates.list().stream().filter(item -> "trip_tpl".equals(item.number())).findFirst().orElseThrow();
            assertFalse(row.enabled());
            assertEquals(List.of(target), row.consumers());
            assertThrows(BizException.class, () -> templates.copy(new BillTemplateForms.Copy(source, "sys.base.tripdisabled", "停用", Map.of("head", "t_sys_tripdisabled"), null)));
        });
    }

    @Test
    void independentCopyUsesOnlyThePublishedDesignAndKeepsItsOwnTables() {
        var templates = context.getBean(BillTemplateService.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var draft = designs.save(draft(MODEL, null));
            var published = designs.publish(new BillDesignForm(KEY, draft.version(), null));
            designs.save(draft(MODEL.replace("事由", "未发布标题"), published.version()));
            assertTrue(templates.sources().stream().anyMatch(row -> KEY.equals(row.objectKey()) && row.publishedVersion() == 1));
            String key = "sys.base.tripduplicate";
            var source = new BillTemplateForms.Source(null, KEY, 1);
            templates.copy(new BillTemplateForms.Copy(source, key, "独立副本", Map.of("head", "t_sys_tripduplicate"), 10L));
            String copyId = jdbc.queryForObject("SELECT id::text FROM t_sys_bill_design WHERE object_key=?", String.class, key);
            verify(context.getBean(WorkspaceGrouping.class)).assign("sys.base", "BILL", copyId, 10L);
            var copy = designs.detail(new BillDesignForm(key, null, null));
            assertEquals("事由", copy.definition().entities().getFirst().fields().getFirst().name());
            assertEquals(KEY, templates.review(new BillTemplateForms.Update(key, copy.version(), null, null, null)).sourceKey());
            assertNull(templates.review(new BillTemplateForms.Update(key, copy.version(), null, null, null)).number());
            assertThrows(BizException.class, () -> templates.copy(new BillTemplateForms.Copy(source, "sys.base.collision", "重名表", Map.of("head", "t_sys_triptest"), null)));
        });
    }

    @Test
    void checksCoverageAndPinnedVersionsAgainBeforeCreatingTemplatesOrCopies() {
        var templates = context.getBean(BillTemplateService.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var draft = designs.save(draft(MODEL, null));
            designs.publish(new BillDesignForm(KEY, draft.version(), null));
            templates.publish(new BillTemplateForms.Publish("private_trip", null, "行程模板", "", "APPLICATION", KEY, 1));
            var template = new BillTemplateForms.Source("private_trip", null, 1);
            String target = "sys.development.tripcopy";
            var rejected = assertThrows(BizException.class, () -> templates.copy(
                    new BillTemplateForms.Copy(template, target, "不可跨应用", Map.of("head", "t_sys_rejected"), null)));
            assertTrue(rejected.getMsg().contains("范围"));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_design WHERE object_key=?", Integer.class, target));
            assertThrows(BizException.class, () -> templates.publish(new BillTemplateForms.Publish("bad_name", null, "行程\0模板", "", "ALL", KEY, 1)));
            assertThrows(BizException.class, () -> templates.publish(new BillTemplateForms.Publish("bad_text", null, "行程模板", "说明\0", "ALL", KEY, 1)));
            assertThrows(BizException.class, () -> templates.publish(new BillTemplateForms.Publish("stale", null, "旧版本", "", "ALL", KEY, 2)));
            assertThrows(BizException.class, () -> templates.status(new BillTemplateForms.Status("private_trip", 1, false)));
            assertThrows(BizException.class, () -> templates.preview(new BillTemplateForms.Source(null, KEY, 2)));
            assertThrows(BizException.class, () -> templates.preview(new BillTemplateForms.Source("private_trip", KEY, 1)));
            assertThrows(BizException.class, () -> templates.preview(new BillTemplateForms.Source("private_trip", null, 2)));
        });
    }

    @Test
    void upgradingReferencedMasterAndFillingByCodeChecksTheCurrentProjectionThenBindsTheNewVersion() {
        String city = "sys.base.citytest";
        String master = """
                {"objectKey":"sys.base.citytest","name":"城市",
                 "entities":[{"id":"head","key":"head","name":"城市","tableName":"t_sys_citytest","fields":[
                 {"id":"title","key":"name","column":"name","name":"名称","type":"TEXT","required":true}]}],
                 "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
                 {"id":"titleInput","type":"Field","fieldId":"title"}]}]},
                 "operations":["save","enable","disable"],"listFields":["title"],"plugins":[],
                 "masterData":{"structure":"FLAT","scope":"ORGANIZATION","lookupFields":[]}}
                """;
        String trip = EVOLVING.replace("\"type\":\"TEXT\",\"required\":false",
                "\"type\":\"REFERENCE\",\"target\":\"BILL\",\"objectRef\":{\"objectKey\":\"sys.base.citytest\",\"version\":1,\"properties\":[]},\"required\":false");
        var delivery = context.getBean(BillDelivery.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            try (var permissions = evolutionPermissions()) {
                delivery.lock(Set.of(city, KEY));
                delivery.install(delivery.plan(city, master, Map.of()));
                delivery.install(delivery.plan(KEY, trip, Map.of()));
                jdbc.update("""
                        INSERT INTO t_sys_citytest(id,number,org_id,name,create_time,update_time,create_user,update_user)
                        VALUES(1001,'CITY',1,'北京',now(),now(),1,1)
                        """);
                insertTripHead();
                var upstream = delivery.plan(city, master.replace("城市", "目的城市"), Map.of());
                var required = trip.replace("\"required\":false", "\"required\":true");
                var fills = List.of(new Fill("channel", "CODE", "CITY", List.of()));
                var candidate = delivery.plan(KEY, required, Map.of(city, upstream.descriptor()), null, fills);
                assertEquals(List.of(), candidate.publicationIssues());
                assertEquals(2, candidate.descriptor().fields().getLast().objectRef().version());
                delivery.install(upstream);
                delivery.install(candidate);
                assertEquals(1001L, jdbc.queryForObject("SELECT channel FROM t_sys_triptest", Long.class));
            }
        });
    }

    @Test
    void deliveryPreviewsUninstalledReferencesWithoutDraftsAndRebindsLocalVersions() {
        var delivery = context.getBean(BillDelivery.class);
        var reader = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        reader.setReadOnly(true);
        String report = REPORT_MODEL.replace("\"version\":1", "\"version\":8");
        var source = reader.execute(status -> delivery.plan(KEY, MODEL, Map.of()));
        var dependent = reader.execute(status -> delivery.plan(REPORT, report, Map.of(KEY, source.descriptor())));
        assertEquals(Set.of(KEY), delivery.references(report));
        assertEquals(Map.of(KEY, "METADATA"), dependent.referenceSources());
        assertEquals(1, dependent.descriptor().fields().get(1).objectRef().version());
        assertEquals(1, dependent.descriptor().fields().get(2).objectRef().version());
        assertTrue(dependent.tables().containsAll(List.of("public.t_sys_tripreport", "public.t_sys_tripreport_refs", "public.idx_t_sys_tripreport_owner")));
        assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_tripreport_refs')::text", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_design WHERE object_key IN (?,?)", Integer.class, KEY, REPORT));
        assertThrows(IllegalStateException.class, () -> delivery.install(source));
        assertThrows(BizException.class, () -> delivery.plan(REPORT, report, Map.of()));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            delivery.lock(Set.of(KEY, REPORT));
            delivery.install(source);
            delivery.install(dependent);
            assertEquals(dependent.definition(), delivery.export(REPORT).definition());
            assertEquals(dependent.referenceSources(), delivery.export(REPORT).referenceSources());
            assertEquals("t_sys_tripreport_refs", jdbc.queryForObject("SELECT to_regclass('public.t_sys_tripreport_refs')::text", String.class));
            var unchanged = delivery.plan(REPORT, report, Map.of());
            assertEquals(1, unchanged.previousVersion());
            assertEquals(unchanged.previous(), unchanged.definition());
            delivery.install(unchanged);
            assertEquals(1, delivery.export(REPORT).version());
            assertThrows(BizException.class, () -> delivery.install(source));
            jdbc.update("DELETE FROM t_sys_feature_data_object WHERE object_name='t_sys_tripreport_refs'");
            assertThrows(BizException.class, () -> delivery.plan(REPORT, report, Map.of()));
        });
        assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_tripreport_refs')::text", String.class));
    }

    @Test
    void deliveryExportsOnlyPublishedDesignAndPreservesLocalChanges() {
        var delivery = context.getBean(BillDelivery.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var first = designs.save(draft(MODEL, null));
            assertThrows(BizException.class, () -> delivery.plan(KEY, MODEL, Map.of()));
            assertThrows(BizException.class, () -> delivery.export(KEY));
            var published = designs.publish(new BillDesignForm(KEY, first.version(), null));
            var original = delivery.export(KEY);
            assertTrue(delivery.list().contains(new BillDelivery.Summary(KEY, "行程计划", 1, false, "BILL", List.of(), false)));
            var upgrade = delivery.plan(KEY, MODEL.replace("行程计划", "出差计划"), Map.of());
            assertEquals(2, upgrade.descriptor().version());
            assertEquals(original.definition(), upgrade.previous());
            designs.save(draft(MODEL.replace("行程计划", "本地未发布"), published.version()));
            assertTrue(delivery.list().contains(new BillDelivery.Summary(KEY, "行程计划", 1, true, "BILL", List.of(), false)));
            assertEquals(original, delivery.export(KEY));
            assertThrows(BizException.class, () -> delivery.plan(KEY, MODEL, Map.of()));
            assertThrows(BizException.class, () -> delivery.install(upgrade));
            assertEquals("本地未发布", designs.detail(new BillDesignForm(KEY, null, null)).definition().name());
        });
    }

    @Test
    void deliveryAndDesignerSerializeFirstWriteEvenWithoutDesignRow() throws Exception {
        var delivery = context.getBean(BillDelivery.class);
        var writer = context.getBean(BillDesignWriter.class);
        database.verifyContention(() -> delivery.lock(Set.of(KEY)), () -> assertNull(writer.lock(KEY)));
    }

    @Test
    void deliveryDoesNotBlockActiveBusinessTransactions() {
        var delivery = context.getBean(BillDelivery.class);
        var installation = new TransactionTemplate(database.transaction.getTransactionManager());
        installation.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        long id = IdWorker.getId();
        jdbc.update("INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user) VALUES(?,?,?,?,1,1)", id, KEY, "行程计划", MODEL);
        try {
            database.transaction.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM t_sys_bill_design WHERE id=? FOR SHARE", Long.class, id);
                var conflict = assertThrows(BizException.class, () -> installation.executeWithoutResult(attempt -> {
                    jdbc.execute("SET LOCAL statement_timeout = '5s'");
                    delivery.lock(Set.of(KEY));
                }));
                assertTrue(conflict.getMessage().contains("单据正在使用"));
            });
            installation.executeWithoutResult(attempt -> delivery.lock(Set.of(KEY)));
        } finally {
            jdbc.update("DELETE FROM t_sys_bill_design WHERE id=?", id);
        }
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

    private static final String APPROVAL_MODEL = MODEL.replace("\"operations\"", "\"workflowEnabled\":true,\"operations\"")
            .replace("save.beforeWrite", "submit.beforeWrite");

    private static BillSaveForm approvalCommand(int publishedVersion, Long id, Integer version) {
        var form = command(id, version, "  交流  ", "2030-02-03");
        return new BillSaveForm(KEY, publishedVersion, 1L, id, version, form.bizDate(), form.values(), form.entries(), UUID.randomUUID());
    }

    @Test
    void closingApprovalKeepsThePublishedFeatureForExistingFlowBindingsOnly() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            var draft = designs.save(draft(APPROVAL_MODEL, null));
            assertFalse(catalog.boundFeatureKeys("sys/base/").containsKey(KEY));
            var enabled = designs.publish(new BillDesignForm(KEY, draft.version(), null));
            assertTrue(catalog.find(KEY).isPresent());
            var off = designs.save(draft(MODEL, enabled.version()));
            designs.publish(new BillDesignForm(KEY, off.version(), null));
            assertTrue(catalog.find(KEY).isEmpty());
            assertTrue(catalog.businesses().stream().noneMatch(item -> KEY.equals(item.key())));
            assertEquals("sys/base/triptest", catalog.boundFeatureKeys("sys/base/").get(KEY));
            assertFalse(catalog.boundFeatureKeys("sys/development/").containsKey(KEY));
        });
    }

    @Test
    void workflowSubmissionBindsSavedValuesAndOnlyTheCurrentRoundCanFinish() {
        var workflow = mock(WorkflowSubmission.class);
        context.getBeanFactory().registerSingleton("submission", workflow);
        var submitted = ArgumentCaptor.forClass(WorkflowSubmission.Command.class);
        when(workflow.submit(submitted.capture())).thenReturn(41L, 42L);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            var initial = designs.save(draft(MODEL, null));
            var plain = designs.publish(new BillDesignForm(KEY, initial.version(), null));
            assertTrue(catalog.find(KEY).isEmpty());
            var enabled = designs.save(draft(APPROVAL_MODEL, plain.version()));
            var published = designs.publish(new BillDesignForm(KEY, enabled.version(), null));
            assertTrue(bills.definition(new BillCommandForm(KEY, null, null, null)).definition().workflowEnabled());
            assertTrue(context.getBean(BillObjectCatalogService.class).describe(KEY).operations().contains(BillDescriptor.Operation.WORKFLOW));
            assertTrue(catalog.businesses().stream().anyMatch(item -> KEY.equals(item.key())));
            var provider = catalog.find(KEY).orElseThrow();
            assertEquals("2", provider.revision());
            assertNull(provider.releasedBusiness("1"));
            assertEquals("sys/base/triptest", provider.featureKey());
            assertEquals(WorkflowBusiness.FieldType.TEXT, provider.conditionFields().get("billId"));

            var request = approvalCommand(2, null, null);
            Long id = Long.valueOf(bills.submit(request));
            var command = submitted.getValue();
            assertEquals(id.toString(), command.variables().get("billId"));
            assertEquals(id.toString(), command.variables().get("billNumber"));
            assertEquals("交流", command.variables().get("reason"));
            assertEquals("2030-02-01", command.variables().get("start"));
            assertFalse(command.snapshot().contains("tableName"));
            assertFalse(command.snapshot().contains("trimText"));
            when(workflow.snapshot(KEY, id, 41L)).thenReturn(command.snapshot());
            var material = new BillApprovalForm(KEY, id, 41L);
            assertEquals("交流", bills.approvalDetail(material).record().values().get("reason"));
            assertEquals(2, bills.businessApprovalDetail(material).publishedVersion());
            when(workflow.findSubmission(request.requestId(), WorkflowSubmission.fingerprint(request)))
                    .thenReturn(new WorkflowSubmission.Receipt(KEY, id, 41L));
            assertEquals(id.toString(), bills.submit(request));
            assertEquals(1, submitted.getAllValues().size());
            assertTrue(assertThrows(BizException.class, () -> bills.save(request)).getMessage().contains("同一新增请求"));
            var detail = new BillCommandForm(KEY, 2, id, null);
            assertEquals(41L, bills.detail(detail).currentInstanceId());
            var list = new BillListForm();
            list.setObjectKey(KEY);
            list.setPublishedVersion(2);
            assertEquals(41L, bills.listPage(list).getRecords().getFirst().currentInstanceId());

            var changed = designs.save(draft(APPROVAL_MODEL.replace("行程计划", "新计划"), published.version()));
            var upgrade = new BillDesignForm(KEY, changed.version(), null);
            assertTrue(assertThrows(BizException.class, () -> designs.plan(upgrade)).getMessage().contains("审批中"));
            assertThrows(BizException.class, () -> provider.lock(id, 99L));
            provider.lock(id, 41L);
            provider.completed(id, 41L, WorkflowBusiness.Outcome.REJECTED);
            var editable = bills.detail(detail);
            assertEquals("A", editable.billStatus());
            assertThrows(BizException.class, () -> bills.delete(new BillCommandForm(KEY, 2, id, editable.version())));
            assertEquals(id.toString(), bills.submit(approvalCommand(2, id, editable.version())));
            assertThrows(BizException.class, () -> provider.completed(id, 41L, WorkflowBusiness.Outcome.APPROVED));
            provider.completed(id, 42L, WorkflowBusiness.Outcome.APPROVED);
            assertEquals("C", bills.detail(detail).billStatus());
            assertEquals(42L, bills.detail(detail).currentInstanceId());
            var latest = designs.publish(upgrade);
            assertEquals("行程计划", catalog.find(KEY).orElseThrow().releasedBusiness("2").name());
            assertEquals("行程计划", bills.approvalDetail(material).definition().name());
            var off = designs.save(draft(MODEL, latest.version()));
            assertTrue(assertThrows(BizException.class, () -> designs.plan(new BillDesignForm(KEY, off.version(), null))).getMessage().contains("审批记录"));
        });
    }

    @Test
    void originalRoundsFollowTheSameApplicantAndOrganizationAsTheInstanceOnTheBill() {
        var workflow = mock(WorkflowSubmission.class);
        context.getBeanFactory().registerSingleton("submission", workflow);
        var submitted = ArgumentCaptor.forClass(WorkflowSubmission.Command.class);
        when(workflow.submit(submitted.capture())).thenReturn(41L);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String model = APPROVAL_MODEL.replace("\"operations\"", "\"dataPolicy\":{\"actions\":[\"read\"]},\"operations\"");
            var saved = designs.save(draft(model, null));
            designs.publish(new BillDesignForm(KEY, saved.version(), null));
            Long id = Long.valueOf(bills.submit(approvalCommand(1, null, null)));
            var request = new BillCommandForm(KEY, 1, id, null);
            var rounds = List.of(new WorkflowSubmission.Round(41L, 12L, "RUNNING", true, "审核", null));
            when(workflow.listBusinessRounds(KEY, id)).thenReturn(rounds);
            when(workflow.snapshot(KEY, id, 41L)).thenReturn(submitted.getValue().snapshot());
            assertEquals(41L, bills.detail(request).currentInstanceId());
            assertEquals(rounds, bills.workflowRounds(request));

            // 本人仍能跨组织查看原单，但原单入口不再提供审批轮次，参与人入口继续按工作流授权读取材料。
            when(user.getOrgId()).thenReturn(2L);
            assertNull(bills.detail(request).currentInstanceId());
            assertTrue(bills.workflowRounds(request).isEmpty());
            verify(workflow).listBusinessRounds(KEY, id);
            assertEquals(id, bills.approvalDetail(new BillApprovalForm(KEY, id, 41L)).record().id());
        });
    }

    @Test
    void loadsPrivateServicesInOneBatchOnlyWhenListingTheAvailableServices() {
        var extension = mock(BillWorkflowServices.class);
        context.getBeanFactory().registerSingleton("services", extension);
        String other = "sys.base.tripother";
        var service = new WorkflowBusiness.BusinessService("push", "生成下游单", List.of(), null, true, true, "1");
        var versions = Map.of(KEY, 1, other, 1);
        when(extension.services(versions)).thenReturn(Map.of(KEY, List.of(service)));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            for (String key : versions.keySet()) {
                var initial = designs.save(draft(APPROVAL_MODEL.replace("triptest", key.substring(key.lastIndexOf('.') + 1)), null));
                designs.publish(new BillDesignForm(key, initial.version(), null));
            }
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            var entries = catalog.businesses();
            assertEquals(2, entries.size());
            org.mockito.Mockito.verifyNoInteractions(extension);
            for (var entry : entries) {
                assertEquals(KEY.equals(entry.key()) ? List.of(service) : List.of(), entry.services());
            }
            verify(extension).services(versions);
            assertEquals(List.of(other), catalog.serviceProviders(other).stream().map(WorkflowBusiness::key).toList());
        });
    }

    @Test
    void serviceUsesTheLockedApplicantAndOrganizationInsteadOfTheTriggerSession() {
        var workflow = mock(WorkflowSubmission.class);
        var extension = mock(BillWorkflowServices.class);
        var users = mock(UserReferenceReader.class);
        var members = mock(OrganizationMemberReader.class);
        context.getBeanFactory().registerSingleton("submission", workflow);
        context.getBeanFactory().registerSingleton("services", extension);
        context.getBeanFactory().registerSingleton("users", users);
        context.getBeanFactory().registerSingleton("members", members);
        var service = new WorkflowBusiness.BusinessService("push", "生成下游单", List.of(), null, true, true, "r1");
        when(extension.services(Map.of(KEY, 1))).thenReturn(Map.of(KEY, List.of(service)));
        when(extension.releasedService(KEY, 1, "push", "r1")).thenReturn(service);
        when(users.requireEnabled(1L)).thenReturn(new UserReference(1L, "U1", "申请人", "employee", null, true));
        when(members.availableOrgIds(1L)).thenReturn(List.of(2L)).thenReturn(List.of(1L));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var initial = designs.save(draft(APPROVAL_MODEL, null));
            designs.publish(new BillDesignForm(KEY, initial.version(), null));
            var provider = context.getBean(WorkflowBusinessCatalog.class).find(KEY).orElseThrow();
            assertEquals(List.of(service), provider.services());
            assertEquals(service, provider.releasedService("push", "r1"));
            assertNull(provider.releasedService("push", "r2"));
            String targetKey = "sys.base.triptarget";
            String targetModel = MODEL.replace("triptest", "triptarget");
            var draft = designs.save(draft(targetModel, null));
            var published = designs.publish(new BillDesignForm(targetKey, draft.version(), null));
            var changed = designs.save(draft(targetModel.replace("行程计划", "行程汇总"), published.version()));
            var upgrade = new BillDesignForm(targetKey, changed.version(), null);
            var target = context.getBean(BillObjectCatalogService.class).describe(targetKey);
            when(extension.validateSubmission(KEY, 1, service)).thenReturn(target);
            when(workflow.submit(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
                WorkflowSubmission.Command command = invocation.getArgument(0);
                provider.prepareServiceSubmission(command.businessId(), service);
                provider.prepareServiceSubmission(command.businessId(), service);
                return 41L;
            });
            Long id = Long.valueOf(bills.submit(approvalCommand(1, null, null)));
            assertTrue(assertThrows(BizException.class, () -> designs.plan(upgrade)).getMessage().contains("转换服务的目标"));
            when(user.getUserId()).thenReturn(99L);
            when(user.getOrgId()).thenReturn(99L);
            var actual = new WorkflowBusiness.ServiceContext(KEY, id, 41L, 1L, 99L, 1L, 1L);
            var forged = List.of(
                    new WorkflowBusiness.ServiceContext(KEY, id, 41L, 99L, 99L, 1L, 1L),
                    new WorkflowBusiness.ServiceContext(KEY, id, 41L, 1L, 99L, 99L, 1L),
                    new WorkflowBusiness.ServiceContext(KEY, id, 41L, 1L, 99L, 1L, 99L));
            forged.forEach(request -> assertThrows(BizException.class, () -> provider.executeBoundService(request, service, Map.of())));
            when(extension.execute(actual, service, Map.of(), new BillWorkflowServices.Approval(1L, 1L, 1)))
                    .thenAnswer(invocation -> {
                        assertEquals(new BillWorkflowIdentity(1L, 1L, false), BillWorkflowIdentity.current());
                        return "generated";
                    }).thenThrow(new BizException(ResultEnum.PARAM_ERROR));
            assertTrue(assertThrows(BizException.class, () -> provider.executeBoundService(actual, service, Map.of()))
                    .getMessage().contains("有效任职"));
            assertEquals("generated", provider.executeBoundService(actual, service, Map.of()));
            assertNull(BillWorkflowIdentity.current());
            assertThrows(BizException.class, () -> provider.executeBoundService(actual, service, Map.of()));
            assertNull(BillWorkflowIdentity.current());
            provider.completed(id, 41L, WorkflowBusiness.Outcome.WITHDRAWN);
            assertThrows(BizException.class, () -> provider.executeBoundService(actual, service, Map.of()));
            when(user.getUserId()).thenReturn(1L);
            when(user.getOrgId()).thenReturn(1L);
            assertEquals(2, designs.publish(upgrade).publishedVersion());
            assertThrows(BizException.class, () -> provider.prepareServiceSubmission(id, service));
        });
    }

    @Test
    void requiredApprovalWithoutWorkflowStillAllowsDrafts() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var initial = designs.save(draft(APPROVAL_MODEL, null));
            designs.publish(new BillDesignForm(KEY, initial.version(), null));
            Long id = Long.valueOf(bills.save(command(null, null, "交流", "2030-02-03")));
            var form = new BillCommandForm(KEY, 1, id, 0);
            assertThrows(BizException.class, () -> bills.submit(command(id, 0, "交流", "2030-02-03")));
            assertTrue(assertThrows(BizException.class, () -> bills.submit(approvalCommand(1, id, 0))).getMessage().contains("未安装工作流"));
            assertEquals("A", bills.detail(form).billStatus());
            assertNull(bills.detail(form).currentInstanceId());
        });
    }

    @Test
    void failureToStartApprovalRollsBackTheSubmission() {
        var workflow = mock(WorkflowSubmission.class);
        context.getBeanFactory().registerSingleton("submission", workflow);
        when(workflow.submit(org.mockito.ArgumentMatchers.any())).thenThrow(new BizException(ResultEnum.PARAM_ERROR, "未启用审批方案"));
        var error = assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var initial = designs.save(draft(APPROVAL_MODEL, null));
            designs.publish(new BillDesignForm(KEY, initial.version(), null));
            bills.submit(approvalCommand(1, null, null));
        }));
        assertTrue(error.getMessage().contains("未启用审批方案"));
        assertNull(jdbc.queryForObject("SELECT to_regclass('public.t_sys_triptest')::text", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_approval WHERE object_key=?", Integer.class, KEY));
    }

    private static String multiReferenceModel() {
        return MODEL.replace("\"type\":\"DATE\"", "\"type\":\"MULTI_REFERENCE\",\"target\":\"USER\"")
                .replace("\"key\":\"dateOrder\",\"event\":\"submit.validate\",\"enabled\":true,\"bindings\":{\"start\":\"start\",\"end\":\"end\"}", "\"key\":\"trimKeyword\",\"event\":\"list.beforeQuery\",\"enabled\":true,\"bindings\":{}");
    }

    @Test
    void multiReferenceOwnershipCoversRelationTable() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String label = "单".repeat(95) + "𠮷据名";
            String model = multiReferenceModel().replace("单头", label);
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
    void firstLocalRegistrationCanPublishDirectlyButReportsThePendingBindingToInstallers() {
        String local = MODEL.replace("\"operations\":[", "\"numbering\":{\"source\":\"LOCAL\"},\"operations\":[");
        var delivery = context.getBean(BillDelivery.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            assertTrue(delivery.plan(KEY, local, Map.of()).pendingNumberBinding());
            designs.save(draft(local, null));
            var request = new BillDesignForm(KEY, 0, null);
            assertTrue(designs.plan(request).stream().anyMatch(step -> step.contains("绑定有效的默认编号规则")));
            designs.publish(request);
            assertEquals(1, jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_number_reference
                     WHERE reference_key='sys/base/triptest.number' AND rule_source='LOCAL' AND default_rule_key IS NULL
                    """, Integer.class));
        });
    }

    @Test
    void publishedNumberingIsAssignedOnlyOnInsertAndIsNotExportedWithCounters() {
        String numbered = MODEL.replace("\"operations\":[", """
                "numbering":{"source":"MANAGED","scopeType":"ORG","resetPeriod":"MONTH","startValue":1,
                "segments":[{"sort":1,"segmentType":"FIXED","value":"CCSQ"},
                            {"sort":2,"segmentType":"DATE","value":"bill.bizDate","format":"yyyyMM"},
                            {"sort":3,"segmentType":"SEQUENCE","length":6}]},
                "operations":[
                """);
        var delivery = context.getBean(BillDelivery.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var plan = delivery.plan(KEY, numbered, Map.of());
            assertFalse(plan.pendingNumberBinding());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_number_reference WHERE reference_key='sys/base/triptest.number'", Integer.class));
            delivery.lock(Set.of(KEY));
            delivery.install(plan);
            var exported = delivery.export(KEY);
            assertTrue(exported.definition().contains("CCSQ"));
            long id = Long.parseLong(bills.save(automaticCreate("申请")));
            bills.submit(command(id, 0, "申请变更", "2030-02-04"));
            bills.submit(automaticCreate("第二份"));
            assertEquals(List.of("CCSQ203001000001", "CCSQ203001000002"),
                    jdbc.queryForList("SELECT number FROM t_sys_triptest ORDER BY number", String.class));
            assertEquals(exported, delivery.export(KEY));
            String local = MODEL.replace("\"operations\":[", "\"numbering\":{\"source\":\"LOCAL\"},\"operations\":[");
            assertTrue(assertThrows(BizException.class, () -> delivery.plan(KEY, local, Map.of())).getMessage().contains("本地编号规则"));
        });
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_number_counter WHERE rule_key='sys/base/triptest.number.managed'", Integer.class));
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
    void publishedActionsRoundTripThroughRoleOverridesAndLimitRecordAccess() {
        var registry = context.getBean(BusinessResourceRegistry.class);
        var design = draft(MODEL.replace("\"operations\":[", "\"dataPolicy\":{\"actions\":[\"read\",\"save\",\"submit\",\"delete\"]},\"operations\":["), null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(design);
            designs.publish(new BillDesignForm(KEY, 0, null));
            long billId = Long.parseLong(bills.save(command(null, null, "授权范围", "2030-02-03")));
            var actions = registry.scopeResources().get(KEY).actions();
            assertEquals(Set.of("READ", "SAVE", "SUBMIT", "DELETE"), actions);
            assertEquals(List.of("read", "save", "submit", "delete"), context.getBean(BillReadinessService.class).inspect(KEY).policy().actions());

            // 按实际角色编辑页的资源标识落库。角色默认全部，资源默认本人，只有读取覆盖为本组织。
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (99151,'trip_scope','范围验证','trip_scope','')");
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary) VALUES (99152,99151,1,'复核',true)");
            jdbc.update("INSERT INTO t_sys_role(id,name,number,default_data_scope) VALUES (99153,'范围验证','trip_scope','ALL')");
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (99154,99151,1,99153)");
            jdbc.update("UPDATE t_sys_role_default SET role_id=NULL");
            var read = actions.stream().filter("READ"::equals).findFirst().orElseThrow();
            var overrides = List.of(new DataScopeRuleSnapshot(KEY, read, "ORG", List.of()), new DataScopeRuleSnapshot(KEY, null, "SELF", List.of()));
            new RoleDataScopeParticipantImpl(scopeRules, scopeOrganizations).replaceRoleRules(99153L, overrides);
            assertEquals(overrides, new DataScopeConfigurationService(scopeRules, scopeOrganizations).roleRules(99153L));

            when(user.getUserId()).thenReturn(99151L);
            when(user.isAdministrator()).thenReturn(false);
            var scopes = new DataScopeService(user, scopeRules, scopeOrganizations, mock(OrgReferenceReader.class), context.getBeanProvider(BusinessResourceRegistry.class));
            var scoped = new BillTableStore(jdbc, (actor, org, key, action) -> scopes.resolve(key, action), null, null);
            assertEquals(billId, scoped.detail(design.definition(), 1L, 99151L, billId).id());
            assertThrows(BizException.class, () -> scoped.requireEditable(design.definition(), 1L, 99151L, billId, 0, false));
        });
    }

    @Test
    void registrationTracksOnlyReleasedVersionsAndSurvivesDeactivation() {
        var registry = context.getBean(BusinessResourceRegistry.class);
        var replica = new BusinessResourceRegistry(List.of(), context.getBean(AttachmentUploadPolicyProvider.class),
                List.of(context.getBean(BillResourceProvider.class)));
        String key = "sys.base.trip_test";
        String source = MODEL.replace(KEY, key).replace("\"operations\":[", "\"dataPolicy\":{\"actions\":[\"read\",\"save\"]},\"operations\":[");
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(source, null));
            assertFalse(registry.scopeResources().containsKey(key));
            designs.publish(new BillDesignForm(key, 0, null));
            replica.requireDataScopeAction(key, "READ");
            assertEquals("行程计划", registry.scopeResources().get(key).name());
            assertEquals(Set.of("READ", "SAVE"), registry.dataScopeActions(key));
            assertThrows(BizException.class, () -> registry.requireDataScopeAction(key, "SUBMIT"));
            assertThrows(BizException.class, () -> registry.requireAllowed(key, "1", sm.system.resource.BusinessResourceAction.READ));
            assertFalse(registry.objectPrefix(key).contains("trip_test"));
            jdbc.update("UPDATE t_sys_app SET enabled=false WHERE number='base'");
            assertFalse(replica.scopeResources().get(key).enabled());
            registry.requireConfigurableAction(key, "SAVE");
            assertThrows(BizException.class, () -> replica.requireDataScopeAction(key, "READ"));
            jdbc.update("UPDATE t_sys_app SET enabled=true WHERE number='base'");
            replica.requireDataScopeAction(key, "READ");
        });
        assertFalse(registry.scopeResources().containsKey(key));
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
    void runtimeDefinitionRequiresNativeOperationAndNeverReadsTheDesignDraft() {
        var gateway = context.getBean(BillObjectGateway.class);
        var read = BillDescriptor.Operation.READ;
        var create = BillDescriptor.Operation.CREATE_DRAFT;
        assertThrows(IllegalStateException.class, () -> gateway.currentDefinition(KEY, read));
        assertThrows(IllegalStateException.class, () -> gateway.authorizedDefinition(KEY, 1, read));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var initial = designs.save(draft(MODEL, null));
            var release = designs.publish(new BillDesignForm(KEY, initial.version(), null));
            designs.save(draft(MODEL.replace("行程计划", "未发布变更"), release.version()));
            String codeKey = "sys.base.code-order";
            jdbc.update("INSERT INTO t_sys_feature(id,feature_key,app_id,default_name) VALUES (-314561,'sys/base/code-order',31,'订单')");
            when(user.isAdministrator()).thenReturn(false);
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:save"));
            assertThrows(BizException.class, () -> gateway.currentDefinition(KEY, read));
            assertThrows(BizException.class, () -> gateway.authorizedDefinition(KEY, 1, create));
            assertThrows(BizException.class, () -> gateway.lockSource(KEY, 1, 22L));
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:detail"));
            assertEquals("行程计划", gateway.currentDefinition(KEY, read).name());
            assertEquals(1, gateway.authorizedDefinition(KEY, 1, read).version());
            assertThrows(BizException.class, () -> gateway.authorizedDefinition(KEY, 2, read));
            assertThrows(BizException.class, () -> gateway.currentDefinition(KEY, create));
            assertThrows(BizException.class, () -> gateway.authorizedDefinition(KEY, 1, BillDescriptor.Operation.QUERY));
            assertEquals(2, gateway.currentDefinition(codeKey, read).version());
            verify(codeProvider).requireAccess(read);
            doThrow(new BizException(ResultEnum.PERMISSION_ERROR, "无权保存")).when(codeProvider).requireAccess(create);
            assertThrows(BizException.class, () -> gateway.authorizedDefinition(codeKey, 2, create));
            doThrow(NotPermissionException.class).when(codeProvider).requireAccess(read);
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> gateway.currentDefinition(codeKey, read)).getCode());
            when(codeProvider.read(123L)).thenThrow(NotPermissionException.class);
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> gateway.header(codeKey, 2, 123L)).getCode());
        });
    }

    @Test
    void receiptPreservesIdenticalRowsAndMutationsContainOnlyPersistedIds() {
        var gateway = context.getBean(BillObjectGateway.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var initial = designs.save(draft(withEntries(MODEL), null));
            designs.publish(new BillDesignForm(KEY, initial.version(), null));
            var row = Map.<String, Object>of("item", "车票");
            var draft = new BillDraft(1L, LocalDate.of(2030, 1, 1), Map.of("reason", "  出差 "), Map.of("costs", List.of(row, row)));
            var receipt = gateway.createDraftWithReceipt(KEY, 1, draft, Map.of("costs", List.of("second", "first")));
            var stored = gateway.lockSource(KEY, 1, receipt.id());
            var rows = stored.entries().get("costs");
            long first = rows.getFirst().id();
            long second = rows.getLast().id();
            assertEquals(Map.of("costs", Map.of("second", first, "first", second)), receipt.rowIds());
            verify(mutations).saved(new BillMutation(KEY, receipt.id(), stored.head().values(), Set.of(first, second), draft.expectedOrgId()));
            var retained = new BillSaveForm.Row(second, row);
            var update = new BillSaveForm(KEY, 1, 1L, receipt.id(), 0, draft.bizDate(), stored.head().values(), Map.of("costs", List.of(retained)));
            bills.save(update);
            verify(mutations).saved(new BillMutation(KEY, receipt.id(), stored.head().values(), Set.of(second), draft.expectedOrgId()));
            bills.delete(new BillCommandForm(KEY, 1, receipt.id(), 1));
            verify(mutations).deleting(KEY, receipt.id(), 1L);
            assertEquals(0, gateway.query(KEY, 1, new BillQuery(1, 10, null)).total());
        });
    }

    @Test
    void objectDirectoryAndOperationsUsePublishedVersionsAndOneTransaction() {
        var objects = context.getBean(BillObjectGateway.class);
        var catalog = context.getBean(BillObjectCatalogService.class);
        var query = new BillQuery(1, 10, null);
        assertThrows(IllegalStateException.class, () -> objects.query(KEY, 1, query));
        assertThrows(IllegalStateException.class, () -> objects.header(KEY, 1, 1L));
        assertThrows(IllegalStateException.class, () -> objects.lockDefinition(KEY, 1));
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
            assertEquals(descriptor, objects.lockDefinition(KEY, 1));
            assertEquals(List.of(BillDescriptor.Operation.QUERY, BillDescriptor.Operation.READ, BillDescriptor.Operation.CREATE_DRAFT,
                    BillDescriptor.Operation.REFERENCE, BillDescriptor.Operation.PREPARE_DRAFT), descriptor.operations());
            assertFalse(catalog.describe(codeKey).operations().contains(BillDescriptor.Operation.PREPARE_DRAFT));
            assertEquals("item", descriptor.entries().getFirst().fields().getFirst().key());
            assertFalse(json.writeValueAsString(descriptor).contains("t_sys_triptest"));
            var date = LocalDate.of(2030, 1, 1);
            var command = new BillDraft(1L, date, Map.of("reason", " 出差 "), Map.of("costs", List.of(Map.of("item", "车票"))));
            var candidate = objects.prepareDraft(KEY, 1, command);
            assertTrue(candidate.skipped().isEmpty());
            assertEquals("出差", candidate.head().values().get("reason"));
            assertEquals("国内", candidate.head().values().get("scope"));
            assertEquals(0, objects.query(KEY, 1, query).total());
            long id = objects.createDraft(KEY, 1, command);
            var source = objects.read(KEY, 1, id);
            assertEquals(source.header(), objects.header(KEY, 1, id));
            assertThrows(BizException.class, () -> objects.header(KEY, 2, id));
            assertEquals("A", source.header().billStatus());
            assertEquals("国内", source.head().values().get("scope"));
            assertEquals("出差", source.head().values().get("reason"));
            assertNull(source.head().values().get("end"));
            assertEquals(source.header(), objects.query(KEY, 1, query).records().getFirst());
            var line = source.entries().get("costs").getFirst();
            assertTrue(line.id() > 0);
            assertEquals("车票", line.data().values().get("item"));
            assertEquals(line.data(), candidate.entries().get("costs").getFirst());
            var target = new BillDraft(1L, date, Map.of("subject", source.head().values().get("reason")), Map.of("lines", List.of(line.data().values())));
            assertThrows(BizException.class, () -> objects.prepareDraft(codeKey, 2, target));
            when(codeProvider.createDraft(target)).thenReturn(123L);
            assertThrows(BizException.class, () -> objects.createDraftWithReceipt(codeKey, 2, target, Map.of("lines", List.of("row"))));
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
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> objects.header(KEY, 1, id)).getCode());
            assertThrows(BizException.class, () -> objects.read(KEY, 1, id));
            assertThrows(BizException.class, () -> objects.createDraft(KEY, 1, command));
            assertThrows(BizException.class, () -> objects.prepareDraft(KEY, 1, command));
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:save"));
            assertThrows(BizException.class, () -> objects.prepareDraft(KEY, 1, command));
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
    void fieldAccessCannotBeBypassedThroughPublishedReferencePropertiesOrTheirFilters() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            designs.save(draft(MODEL, null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            var id = bills.save(command(null, null, "交流", "2030-02-03"));
            designs.save(draft(REPORT_MODEL.replace("\"id\":\"plan\",", "\"id\":\"plan\",\"required\":true,"), null));
            designs.publish(new BillDesignForm(REPORT, 0, null));
            var objects = context.getBean(BillObjectGateway.class);
            var draft = new BillDraft(1L, LocalDate.of(2030, 2, 4), Map.of("trip", id, "period", "2030-02", "others", List.of(id)), Map.of());
            long report = objects.createDraft(REPORT, 1, draft);
            var readiness = context.getBean(BillReadinessService.class);
            var info = readiness.inspect(REPORT);
            var snapshot = new BillApprovalVO(1, BillPageProjection.approval(json.readValue(REPORT_MODEL, BillDefinitionForm.class)),
                    bills.detail(new BillCommandForm(REPORT, 1, report, null)));
            assertEquals("2030-02-01", snapshot.record().labels().get("others." + id + ".field:start"));
            assertTrue(readiness.checkInputs(info, 1L, 1L, false, true).isEmpty());
            context.getBean(BillFieldAccessService.class).save(new BillFieldAccessForm(KEY, 1, 0, List.of(new BillFieldAccessForm.Grant("start", List.of(), List.of()))));
            var findings = readiness.checkInputs(info, 1L, 1L, false, true);
            assertTrue(findings.stream().anyMatch(item -> item.blocked() && item.reason().contains("行程不可读取")));
            assertTrue(findings.stream().anyMatch(item -> !item.blocked() && item.reason().contains("相关行程不可读取")));
            assertTrue(readiness.checkInputs(info, 1L, 1L, false, false).stream().noneMatch(BillReadinessService.Finding::blocked));
            assertTrue(readiness.checkInputs(info, 1L, null, false, true).isEmpty());
            when(user.isAdministrator()).thenReturn(false);
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:tripreport:listPage", "sys:base:tripreport:detail", "sys:base:tripreport:save",
                    "sys:base:triptest:listPage", "sys:base:triptest:detail"));
            var historical = context.getBean(BillRuntimeReader.class).historical(snapshot).record();
            assertFalse(historical.labels().keySet().stream().anyMatch(label -> label.endsWith(".field:start")));
            assertEquals("交流", historical.labels().get("trip.name"));
            var masked = objects.read(REPORT, 1, report).head().references().get("trip").getFirst();
            assertTrue(masked.available());
            assertEquals(Map.of("billStatus", "A"), masked.properties());
            var options = new BillReferenceForm();
            options.setObjectKey(REPORT);
            options.setPublishedVersion(1);
            options.setFieldId("plan");
            options.setFilterValue("2030-02");
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> bills.referenceOptions(options)).getCode());
            assertThrows(BizException.class, () -> objects.prepareDraft(REPORT, 1, draft));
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
            var candidate = objects.prepareDraft(REPORT, 1, new BillDraft(1L, date, values, Map.of()));
            long report = objects.createDraft(REPORT, 1, new BillDraft(1L, date, values, Map.of()));
            var saved = objects.read(REPORT, 1, report);
            assertEquals(saved.head(), candidate.head());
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
            assertFalse(masked.available());
            assertTrue(masked.properties().isEmpty());
            assertNull(masked.name());
            assertEquals("引用已失效", bills.listPage(list).getRecords().getFirst().labels().get("trip"));
        });
    }

    @Test
    void writebackLocksAuthorizedSourceAndOnlyChangesPublishedAccumulators() {
        var writeback = context.getBean(BillWriteback.class);
        var changes = Map.of("paidId", new BigDecimal("100.00"), "countId", BigDecimal.ONE);
        assertThrows(IllegalStateException.class, () -> writeback.accumulate(KEY, 1L, changes));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var source = MODEL.replace("\"fields\":[", """
                    "fields":[{"id":"paidId","key":"paid","column":"paid_amount","name":"已报销","type":"DECIMAL","rules":{"readOnly":true,"defaultValue":"0","min":"0","max":"200"}},
                    {"id":"countId","key":"times","column":"times","name":"报销次数","type":"INTEGER","rules":{"readOnly":true}},
                    """).replace("\"type\":\"FieldPanel\",\"children\":[", """
                    "type":"FieldPanel","children":[{"id":"paidInput","type":"Field","fieldId":"paidId"},{"id":"timesInput","type":"Field","fieldId":"countId"},
                    """);
            designs.save(draft(source, null));
            designs.publish(new BillDesignForm(KEY, 0, null));
            var objects = context.getBean(BillObjectGateway.class);
            var add = command(null, null, "参会", "2030-02-03");
            long id = objects.createDraft(KEY, 1, new BillDraft(1L, add.bizDate(), add.values(), Map.of()));

            when(user.getOrgId()).thenReturn(2L);
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> writeback.accumulate(KEY, id, changes)).getCode());
            when(user.getOrgId()).thenReturn(1L);
            when(user.getUserId()).thenReturn(2L);
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> writeback.accumulate(KEY, id, changes)).getCode());
            when(user.getUserId()).thenReturn(1L);
            when(user.isAdministrator()).thenReturn(false);
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:detail"));
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> writeback.accumulate(KEY, id, changes)).getCode());
            when(grants.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:triptest:listPage", "sys:base:triptest:detail", "sys:base:triptest:save", "sys:base:triptest:submit"));
            writeback.accumulate(KEY, id, changes);
            var saved = objects.read(KEY, 1, id);
            assertEquals("A", saved.header().billStatus());
            assertEquals(1, saved.header().version());
            assertEquals("100.00", saved.head().values().get("paid"));
            assertEquals("1", saved.head().values().get("times"));
            assertThrows(BizException.class, () -> writeback.accumulate(KEY, id, Map.of("paid", BigDecimal.ONE)));
            assertThrows(BizException.class, () -> writeback.accumulate(KEY, id, Map.of("paidId", BigDecimal.ONE, "countId", new BigDecimal("1.1"))));
            assertThrows(BizException.class, () -> writeback.accumulate(KEY, id, Map.of("paidId", new BigDecimal("101"))));
            assertEquals(saved, objects.read(KEY, 1, id));

            bills.submit(new BillSaveForm(KEY, 1, 1L, id, 1, add.bizDate(), saved.head().values(), Map.of()));
            writeback.accumulate(KEY, id, Map.of("paidId", new BigDecimal("20")));
            writeback.accumulate(KEY, id, Map.of("paidId", BigDecimal.ZERO));
            var submitted = objects.read(KEY, 1, id);
            assertEquals("B", submitted.header().billStatus());
            assertEquals(3, submitted.header().version());
            assertEquals("120.00", submitted.head().values().get("paid"));
            writeback.accumulate(KEY, id, Map.of("paidId", new BigDecimal("-120"), "countId", BigDecimal.ONE.negate()));
            var reversed = objects.read(KEY, 1, id);
            assertEquals("B", reversed.header().billStatus());
            assertEquals(4, reversed.header().version());
            assertEquals("0.00", reversed.head().values().get("paid"));
            assertEquals("0", reversed.head().values().get("times"));
        });
    }

    private BillDesignForm draft(String source, Integer version) {
        return new BillDesignForm(null, version, json.readValue(source, BillDefinitionForm.class));
    }

    private static BillSaveForm automaticCreate(String reason) {
        var form = command(null, null, reason, "2030-02-03");
        return new BillSaveForm(KEY, 1, 1L, null, null, form.bizDate(), form.values(), form.entries(), java.util.UUID.randomUUID());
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
