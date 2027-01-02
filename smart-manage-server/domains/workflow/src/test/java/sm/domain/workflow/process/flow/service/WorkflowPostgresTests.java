package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.message.inbox.contract.InboxNotificationCommand;
import sm.domain.sys.message.inbox.contract.InboxNotificationPublisher;
import sm.domain.workflow.process.flow.constant.FlowPermission;
import sm.domain.workflow.process.flow.converter.FlowConverterImpl;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.CommandMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.mapper.EventMapper;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.mapper.NoticeMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.NoticeEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.domain.workflow.process.flow.model.form.BindingEnableForm;
import sm.domain.workflow.process.flow.model.form.BindingForm;
import sm.domain.workflow.process.flow.model.form.BindingHistoryForm;
import sm.domain.workflow.process.flow.model.form.DesignDeleteForm;
import sm.domain.workflow.process.flow.model.form.DesignForm;
import sm.domain.workflow.process.flow.model.form.FlowPageForm;
import sm.domain.workflow.process.flow.model.form.InterventionForm;
import sm.domain.workflow.process.flow.model.form.PublishForm;
import sm.domain.workflow.process.flow.model.form.ReleaseAuthorizationForm;
import sm.domain.workflow.process.flow.model.form.SimulationForm;
import sm.domain.workflow.process.flow.model.form.TaskCompleteForm;
import sm.domain.workflow.process.flow.model.form.TaskReassignForm;
import sm.domain.workflow.process.flow.model.form.WithdrawForm;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.exception.BizException;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnlyAspect;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowBusiness.ServiceContext;
import sm.system.workflow.WorkflowInstallation;
import sm.system.workflow.WorkflowInstallation.Plan;
import sm.system.workflow.WorkflowReview.Route;
import sm.system.workflow.WorkflowReview.Settings;
import sm.system.workflow.WorkflowSubmission;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 使用真实表、主单事务、行锁和数据库回执。只替换外围业务和身份来源。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class WorkflowPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(DesignMapper.class, ReleaseMapper.class, BindingMapper.class, InstanceMapper.class, TaskMapper.class, EventMapper.class, NoticeMapper.class, CommandMapper.class);
    private final OrganizationMemberReader members = mock(OrganizationMemberReader.class);
    private final UserReferenceReader users = mock(UserReferenceReader.class);
    private final OrgReferenceReader orgs = mock(OrgReferenceReader.class);
    private final CurrentUserContext current = mock(CurrentUserContext.class);
    private final WorkflowBusiness provider = mock(WorkflowBusiness.class);
    private final WorkflowBusiness calculator = mock(WorkflowBusiness.class);
    private final InboxNotificationPublisher publisher = mock(InboxNotificationPublisher.class);
    private final ThreadLocal<Long> actor = ThreadLocal.withInitial(() -> 101L);
    private InstanceMapper instances;
    private WorkflowOrgImpactService orgImpact;
    private TaskMapper tasks;
    private ExecutionWriter writer;
    private NoticeMapper notices;
    private SubmissionService submissions;
    private DesignTxService designs;
    private DesignService directoryService;
    private WorkflowDeliveryService delivery;
    private WorkflowInstallation installation;
    private RuntimeTxService commands;
    private RuntimeService runtime;
    private String business;
    private final Long document = 23L;

    @BeforeAll
    static void migrate() {
        var jdbc = new PostgresWriteFixture().jdbc;
        assertTrue(jdbc.queryForObject("select current_database()", String.class).startsWith("smart_manage_verify_"));
        var platform = Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/platform/migration").cleanDisabled(true).validateMigrationNaming(true).load();
        try (var context = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            context.getBean(FlywayMigrationStrategy.class).migrate(platform);
        }
    }

    @BeforeEach
    void setup() throws Exception {
        business = "test." + UUID.randomUUID();
        var session = database.session("mapper/workflow/process/BindingMapper.xml");
        session.getConfiguration().getInterceptors().stream()
                .filter(MybatisPlusInterceptor.class::isInstance).map(MybatisPlusInterceptor.class::cast).findFirst().orElseThrow()
                .addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenAnswer(call -> actor.get());
        GlobalConfigUtils.getGlobalConfig(session.getConfiguration()).setMetaObjectHandler(new BaseEntityAuditMetaObjectHandler(operator));
        instances = session.getMapper(InstanceMapper.class);
        tasks = session.getMapper(TaskMapper.class);
        notices = session.getMapper(NoticeMapper.class);
        var releases = session.getMapper(ReleaseMapper.class);
        var bindings = session.getMapper(BindingMapper.class);
        orgImpact = new WorkflowOrgImpactService(bindings, instances);
        when(current.getUserId()).thenAnswer(call -> actor.get());
        when(current.isAdministrator()).thenReturn(true);
        when(orgs.requireAvailable(11L)).thenReturn(new OrgReference(11L, null, "org", "总部", "org", "总部", "COMPANY", true, false));
        var features = mock(FeaturePathReader.class);
        var path = new FeaturePath(1L, "测试", 1, 2L, "流程", 1, 3L, "test/process/sample", "申请", 1, true);
        var calculationPath = new FeaturePath(4L, "办公", 2, 5L, "辅助", 1, 6L, "office/tools/calendar", "日历", 1, true);
        when(features.findVisiblePaths(any())).thenReturn(List.of(path, calculationPath));
        when(features.lockVisibleFeature(path.featureKey())).thenReturn(true);
        when(features.lockVisibleFeature(calculationPath.featureKey())).thenReturn(true);
        when(features.findBoundPath(path.featureKey())).thenReturn(java.util.Optional.of(path));
        when(provider.featureKey()).thenReturn(path.featureKey());
        when(provider.key()).thenReturn(business);
        when(provider.conditionFields()).thenReturn(Map.of("days", FieldType.NUMBER));
        when(calculator.featureKey()).thenReturn(calculationPath.featureKey());
        when(calculator.key()).thenReturn("office.calendar");
        var directory = new BusinessDirectory(List.of(provider, calculator), List.of());
        var definitions = session.getMapper(DesignMapper.class);
        var local = new DeliveryBaseline(definitions, releases);
        delivery = new WorkflowDeliveryService(new DeliveryCompiler(local, directory, features), releases, bindings, users, mock(RoleReferenceReader.class));
        var secured = new AspectJProxyFactory(new FlowPrivilegeService(directory, features));
        secured.addAspect(new AdministratorOnlyAspect(current));
        FlowPrivilegeService privilege = secured.getProxy();
        Map<Long, UserReference> people = Map.of(101L, person(101L), 102L, person(102L), 103L, person(103L));
        when(users.require(anyLong())).thenAnswer(call -> people.get((Long) call.getArgument(0)));
        when(users.requireEnabled(anyLong())).thenAnswer(call -> people.get((Long) call.getArgument(0)));
        when(users.requireEnabledByIds(any())).thenReturn(people);
        when(users.findByIds(any())).thenReturn(people);
        when(members.resolveMembers(anyLong(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenAnswer(call -> call.<java.util.Set<Long>>getArgument(1).stream().filter(people::containsKey).sorted().toList());
        writer = new ExecutionWriter(instances, releases, tasks, session.getMapper(EventMapper.class), notices, users, members, directory);
        var designWriter = new DesignWriter(definitions, releases, bindings, current, directory, orgs, privilege, features);
        designs = new DesignTxService(mock(SolutionOwnership.class), mock(WorkspaceGrouping.class), designWriter, new FlowConverterImpl(), directory, features);
        installation = new WorkflowInstallationService(definitions, bindings, members, orgs, local, designWriter);
        submissions = new SubmissionService(instances, bindings, releases, tasks, current, users, orgs, directory, writer, members);
        directoryService = new DesignService(session.getMapper(DesignMapper.class), releases, bindings, current, directory, new FlowConverterImpl(), designs, submissions, orgs, null, features, users, privilege);
        commands = new RuntimeTxService(writer, instances, tasks, session.getMapper(CommandMapper.class), notices, users, current, directory, privilege, releases, publisher);
        runtime = new RuntimeService(current, instances, session.getMapper(EventMapper.class), tasks, releases, new FlowConverterImpl(), submissions, commands, notices, members, directory, database.transaction.getTransactionManager());
    }

    private UserReference person(Long id) {
        return new UserReference(id, id.toString(), "用户" + id, "test" + id, null, true);
    }

    @Test
    void workspaceScopesByRegisteredFeatureAndUsesExactFlowAndServiceKeys() {
        when(provider.revision()).thenReturn("1");
        publish(FlowRulesTests.MODEL);
        var features = mock(FeaturePathReader.class);
        // 已保存流程的来源功能随后隐藏。工作台应能查阅、定位及锁定归组，新建仍只能选可见功能。
        var source = new FeaturePath(1L, "测试", 1, 2L, "流程", 1, 3L, provider.featureKey(), "申请", 1, false);
        var other = new FeaturePath(1L, "测试", 1, 2L, "流程", 1, 4L, "test/process/leave", "请假", 2, true);
        var leave = mock(WorkflowBusiness.class);
        when(leave.key()).thenReturn("leave." + business);
        when(leave.fieldHints()).thenReturn(Map.of("bizDate", new WorkflowBusiness.FieldHint(WorkflowBusiness.InputKind.DATE, List.of())));
        when(leave.featureKey()).thenReturn(other.featureKey());
        var keys = Set.of(source.featureKey(), other.featureKey());
        when(features.findVisiblePaths(keys)).thenReturn(List.of(other));
        when(features.findBoundPaths(keys)).thenReturn(List.of(source, other));
        var directory = new BusinessDirectory(List.of(provider, leave), List.of());
        var candidates = directory.visibleBusinesses(features);
        assertEquals(1, candidates.size());
        assertEquals(leave.key(), candidates.getFirst().getKey());
        assertEquals(leave.fieldHints(), candidates.getFirst().getFieldHints());
        var workspace = new WorkflowWorkspaceService(database.jdbc, directory, features);
        try (var permissions = org.mockito.Mockito.mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            var all = new WorkspaceFlows.Query("test.process", business, null, null, false, 0, 10);
            var page = workspace.page(all);
            assertEquals(1L, page.total());
            var design = page.records().getFirst();
            assertEquals(business, design.business());
            assertEquals(1, design.publishedVersion());
            assertEquals(0L, workspace.page(new WorkspaceFlows.Query("office.tools", business, null, null, false, 0, 10)).total());
            assertEquals(0L, workspace.page(new WorkspaceFlows.Query("test.process", business, null, Set.of(design.id()), true, 0, 10)).total());
            assertEquals(1L, workspace.page(new WorkspaceFlows.Query("test.process", null, null, Set.of(design.id()), false, 0, 10)).total());
            assertEquals(List.of(design), workspace.related("test.process", "test.process.sample", null, Set.of()));
            assertEquals(List.of(design), workspace.related("test.process", null, null, Set.of(business)));
            assertEquals("test.process.sample", workspace.usage("test.process", design.id()).objectKey());
            assertEquals(List.of(1), workspace.versions("test.process", design.id()));
            assertEquals(List.of(), workspace.versions("office.tools", design.id()));
            var frozen = workspace.snapshots(Set.of("test.process"), false, design.id(), 1);
            assertEquals(1, frozen.size());
            assertEquals(1, frozen.getFirst().version());
            assertEquals("test.process.sample", frozen.getFirst().objectKey());
            assertEquals("1", frozen.getFirst().businessRevision());
            assertTrue(workspace.earlierApprovals(Set.of("test.process")).isEmpty());
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                // 发布第二版后，原审批方案仍在使用第一版。查看设计不等于能查看审批方案。
                var currentDesign = directoryService.detail(Long.valueOf(design.id()));
                designs.publish(new PublishForm(currentDesign.getId(), currentDesign.getVersion()));
                assertEquals(frozen, workspace.earlierApprovals(Set.of("test.process")));
                assertEquals(frozen, workspace.earlierApprovals(Set.of("test.process", "office.tools")));
                assertEquals(List.of(), workspace.earlierApprovals(Set.of("office.tools")));
                permissions.when(() -> StpUtil.hasPermission(FlowPermission.MANAGEMENT_DETAIL)).thenReturn(false);
                assertTrue(workspace.earlierApprovals(Set.of("test.process")).isEmpty());
                permissions.when(() -> StpUtil.hasPermission(FlowPermission.MANAGEMENT_DETAIL)).thenReturn(true);
                database.jdbc.update("UPDATE t_workflow_binding SET enabled=false WHERE definition_id=?", Long.valueOf(design.id()));
                assertTrue(workspace.earlierApprovals(Set.of("test.process")).isEmpty());
            });
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                workspace.lock("test.process", design.id());
                database.jdbc.update("UPDATE t_workflow_design SET model=? WHERE id=?", """
                        {"nodes":[{"type":"service","service":"test.process.sample:createExpense"}]}
                        """, Long.valueOf(design.id()));
                assertEquals(List.of("test.process.sample:createExpense"), workspace.usage("test.process", design.id()).services());
                assertEquals(List.of(design), workspace.related("test.process", null, "test.process.sample:createExpense", Set.of()));
                assertEquals(List.of(), workspace.related("test.process", null, "createExpense", Set.of()));
                database.jdbc.update("UPDATE t_workflow_design SET model=? WHERE id=?", """
                        {"nodes":[{"type":"script","service":"test.process.sample:createExpense"},
                                  {"type":"script","script":"// test.process.sample:ignored"}]}
                        """, Long.valueOf(design.id()));
                assertEquals(List.of("test.process.sample:createExpense"), workspace.usage("test.process", design.id()).services());
                assertEquals(List.of(design), workspace.related("test.process", null, "test.process.sample:createExpense", Set.of()));
                assertEquals(List.of(), workspace.related("test.process", null, "test.process.sample:ignored", Set.of()));
                var snapshots = workspace.snapshots(Set.of("test.process"), true, design.id(), null);
                assertNull(snapshots.getFirst().businessRevision());
                assertEquals(2, snapshots.getFirst().nodes().size());
                assertEquals("test.process.sample:createExpense", snapshots.getFirst().nodes().getFirst().service());
                assertEquals(null, snapshots.getFirst().nodes().getLast().service());
                assertEquals(frozen, workspace.snapshots(Set.of("test.process"), false, design.id(), 1));
                // 模拟首次保存前切换来源而保留旧节点，同应用其他单据的私有服务不能反查为本流程调用。
                database.jdbc.update("UPDATE t_workflow_design SET business_type=? WHERE id=?", leave.key(), Long.valueOf(design.id()));
                assertEquals("test.process.leave", workspace.usage("test.process", design.id()).objectKey());
                assertEquals(List.of(), workspace.related("test.process", null, "test.process.sample:createExpense", Set.of()));
            });
        }
    }

    private void publish(String model) {
        database.transaction.executeWithoutResult(status -> {
            var draft = new DesignForm();
            draft.setBusinessType(business);
            draft.setCode(business);
            draft.setName("审批测试");
            draft.setModel(model);
            var saved = designs.save(draft);
            var release = designs.publish(new PublishForm(saved.getId(), saved.getVersion()));
            assertEquals(2, FlowRules.read(saved.getModel()).path("schemaVersion").intValue());
            assertEquals(2, FlowRules.read(release.getModel()).path("schemaVersion").intValue());
            var binding = new BindingForm();
            binding.setName("总部方案");
            binding.setDefinitionId(release.getDefinitionId());
            binding.setReleaseId(release.getId());
            binding.setPriority(100);
            var rule = designs.saveBinding(binding);
            designs.enable(new BindingEnableForm(rule.getId(), rule.getVersion(), true));
        });
    }

    @Test
    void impactCountsDirectBindingsAndRunningInstancesWithoutCountingGlobalBindings() {
        var selected = List.of(11L);
        long initial = orgImpact.countReferences(selected).stream().mapToLong(item -> item.count()).sum();
        publish(FlowRulesTests.MODEL);
        assertEquals(initial, orgImpact.countReferences(selected).stream().mapToLong(item -> item.count()).sum());
        Long instanceId = database.transaction.execute(status -> submissions.submit(request()));
        assertEquals(initial + 1, orgImpact.countReferences(selected).stream().mapToLong(item -> item.count()).sum());
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("UPDATE t_workflow_binding SET org_id=11 WHERE id=?", instances.selectById(instanceId).getBindingId());
            assertEquals(initial + 2, orgImpact.countReferences(selected).stream().mapToLong(item -> item.count()).sum());
        });
    }

    private TaskCompleteForm approval(Long id, Integer version) {
        return new TaskCompleteForm(id, version, UUID.randomUUID().toString(), true, null);
    }

    private WithdrawForm withdrawal(Long id, Integer version) {
        return new WithdrawForm(id, version, UUID.randomUUID().toString());
    }

    private WorkflowSubmission.Command request() {
        return request("APP001");
    }

    private WorkflowSubmission.Command request(String number) {
        return new WorkflowSubmission.Command(business, document, number, 11L, 101L, UUID.randomUUID(), "digest", "{\"days\":4}", Map.of("days", "4"));
    }

    private InstanceEntity advance(Long id) {
        var row = instances.selectById(id);
        for (int step = 0; step < 16 && row.getStatus().equals("RUNNING") && !row.getPending().isEmpty(); step++) {
            var observed = row;
            database.transaction.executeWithoutResult(status -> commands.progress(observed, null));
            row = instances.selectById(id);
        }
        return row;
    }

    private List<TaskEntity> tasks(Long id) {
        return tasks.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getInstanceId, id).orderByAsc(TaskEntity::getAssigneeId));
    }

    @Test
    void simulationAndSubmissionIgnoreDisabledParentWhenStartConditionDoesNotMatch() {
        publish(FlowRulesTests.MODEL);
        var query = new FlowPageForm();
        query.setBusinessType(business);
        var global = directoryService.bindings(query).getRecords().getFirst();
        var form = new BindingForm();
        form.setName("集团长假");
        form.setDefinitionId(global.getDefinitionId());
        form.setReleaseId(global.getReleaseId());
        form.setPriority(120);
        form.setOrgId(10L);
        form.setIncludeChildren(true);
        form.setCondition("{\"field\":\"days\",\"operator\":\"GT\",\"value\":5}");
        when(orgs.requireAvailable(10L)).thenReturn(new OrgReference(10L, null, "group", "集团", "group", "集团", "GROUP", true, false));
        when(orgs.requireScopeIds(10L, true)).thenReturn(List.of(10L, 11L));
        database.transaction.executeWithoutResult(status -> {
            var saved = designs.saveBinding(form);
            designs.enable(new BindingEnableForm(saved.getId(), saved.getVersion(), true));
        });
        when(orgs.requireAvailable(10L)).thenThrow(FlowRules.invalid("组织已停用或已封存"));
        var simulation = new SimulationForm();
        simulation.setBusinessType(business);
        simulation.setOrgId(11L);
        simulation.setVariables(Map.of("days", "6"));
        assertTrue(directoryService.simulateBinding(simulation).getReason().contains("组织已停用"));

        simulation.setVariables(Map.of("days", "4"));
        var preview = directoryService.simulateBinding(simulation);
        assertTrue(preview.isMatched());
        assertEquals(global.getId(), preview.getBinding().getId());
        Long instanceId = database.transaction.execute(status -> submissions.submit(request()));
        assertEquals(global.getId(), instances.selectById(instanceId).getBindingId());
    }

    @Test
    void bindingDetailUsesReleaseAndOrganizationSnapshotsWithoutInventingAnAllOrganizationsReference() {
        publish(FlowRulesTests.MODEL);
        var query = new FlowPageForm();
        query.setBusinessType(business);
        var global = directoryService.bindings(query).getRecords().getFirst();
        var detail = directoryService.binding(global.getId());
        assertEquals(null, detail.getOrg());
        assertEquals(global.getDefinitionId(), detail.getDefinition().id());
        assertEquals("审批测试", detail.getDefinition().name());
        assertEquals(business, detail.getDefinition().businessType());

        var form = new BindingForm();
        form.setName("仅总部");
        form.setDefinitionId(detail.getDefinition().id());
        form.setReleaseId(detail.getReleaseId());
        form.setPriority(120);
        form.setOrgId(11L);
        var scoped = database.transaction.execute(status -> directoryService.saveBinding(form));
        assertEquals(11L, scoped.getOrg().id());
        assertEquals("总部", scoped.getOrg().name());
        assertEquals(scoped, directoryService.binding(scoped.getId()));

        form.setId(scoped.getId());
        form.setVersion(scoped.getVersion());
        form.setOrgId(null);
        var cleared = database.transaction.execute(status -> directoryService.saveBinding(form));
        assertEquals(null, cleared.getOrg());
        assertEquals(cleared, directoryService.binding(scoped.getId()));
    }

    @Test
    void designAndBindingListsResolveTheirOwnAuditUsersAndRespectTreeFilters() {
        publish(FlowRulesTests.MODEL);
        var form = new FlowPageForm();
        form.setBusinessTypes(List.of(business, "missing"));
        var original = directoryService.designs(form).getRecords().getFirst();
        assertEquals("用户101", original.getCreateUserName());
        assertEquals(101L, original.getCreatorId());
        assertTrue(original.getCreateTime() != null);
        assertEquals(null, original.getModel());
        form.setBusinessTypes(List.of());
        assertTrue(directoryService.designs(form).getRecords().isEmpty());
        form.setBusinessTypes(List.of("missing"));
        assertTrue(directoryService.designs(form).getRecords().isEmpty());

        form.setBusinessTypes(null);
        form.setBusinessType(business);
        var binding = directoryService.bindings(form).getRecords().getFirst();
        assertTrue(binding.getCreateTime() != null);
        actor.set(102L);
        database.transaction.executeWithoutResult(status -> {
            var change = new DesignForm();
            change.setId(original.getId());
            change.setVersion(original.getVersion());
            change.setCode(original.getCode());
            change.setBusinessType(business);
            change.setName("修改后的名称");
            change.setModel(FlowRulesTests.MODEL);
            designs.save(change);
            designs.enable(new BindingEnableForm(binding.getId(), binding.getVersion(), false));
        });
        var edited = directoryService.designs(form).getRecords().getFirst();
        assertEquals("审批测试", directoryService.binding(binding.getId()).getDefinition().name());
        assertEquals(original.getCreateTime(), edited.getCreateTime());
        assertEquals("用户101", edited.getCreateUserName());
        assertEquals("用户102", edited.getUpdateUserName());
        var disabled = directoryService.bindings(form).getRecords().getFirst();
        assertEquals(binding.getCreateTime(), disabled.getCreateTime());
        assertEquals("用户101", disabled.getCreateUserName());
        assertEquals("用户102", disabled.getUpdateUserName());
    }

    @Test
    void deletionRequiresTheCurrentVersionAndANeverPublishedDefinition() {
        var form = new DesignForm();
        form.setBusinessType(business);
        form.setCode(business);
        form.setName("未发布草稿");
        form.setModel(FlowRulesTests.MODEL);
        var draft = database.transaction.execute(status -> directoryService.save(form));
        assertEquals(provider.key(), draft.getBoundBusiness().getKey());
        assertEquals(directoryService.detail(draft.getId()).getBoundBusiness(), draft.getBoundBusiness());
        var stale = new DesignDeleteForm(draft.getId(), draft.getVersion());
        form.setId(draft.getId());
        form.setVersion(draft.getVersion());
        form.setName("已修改");
        var updated = database.transaction.execute(status -> directoryService.save(form));
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> directoryService.delete(stale)));
        assertEquals("已修改", directoryService.detail(draft.getId()).getName());
        var currentDraft = new DesignDeleteForm(updated.getId(), updated.getVersion());
        database.transaction.executeWithoutResult(status -> directoryService.delete(currentDraft));
        assertThrows(BizException.class, () -> directoryService.detail(draft.getId()));

        // 删除释放编码，但复用同一编码的发布版不能再被当成草稿。
        publish(FlowRulesTests.MODEL);
        var query = new FlowPageForm();
        query.setBusinessType(business);
        var published = directoryService.designs(query).getRecords().getFirst();
        var publishedRequest = new DesignDeleteForm(published.getId(), published.getVersion());
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> directoryService.delete(publishedRequest)));
        assertEquals(1, directoryService.versions(published.getId()).size());
        assertEquals(1, directoryService.detail(published.getId()).getPublishedVersion());
    }

    @Test
    void protectedDraftRequiresAdministratorAndCannotBeDeletedDuringPublication() throws Exception {
        var form = new DesignForm();
        form.setBusinessType(business);
        form.setCode(business);
        form.setName("自动化流程");
        form.setModel(FlowRulesTests.MODEL.replace("\"type\":\"message\"", "\"type\":\"script\",\"script\":\"return true;\""));
        var draft = database.transaction.execute(status -> directoryService.save(form));
        var removal = new DesignDeleteForm(draft.getId(), draft.getVersion());
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR, "仅管理员可使用")).doNothing().when(current).checkAdministrator();
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> directoryService.delete(removal)));
        // 发布事务持有同一行时，删除即使通过原版本检查，也不得在发布提交后删除定义。
        database.verifyContention(() -> directoryService.publish(new PublishForm(draft.getId(), draft.getVersion())),
                () -> assertThrows(BizException.class, () -> directoryService.delete(removal)));
        assertEquals(1, directoryService.detail(draft.getId()).getPublishedVersion());
        assertEquals(1, directoryService.versions(draft.getId()).size());
    }

    @Test
    void publishedVersionsUseOneIdentityCheckAndHideScriptsFromNonAdministrators() {
        publish(FlowRulesTests.MODEL.replace("\"type\":\"message\"", "\"type\":\"script\",\"script\":\"return true;\""));
        var form = new FlowPageForm();
        form.setBusinessType(business);
        var original = directoryService.designs(form).getRecords().getFirst();
        database.transaction.executeWithoutResult(status -> designs.publish(new PublishForm(original.getId(), original.getVersion())));
        when(current.isAdministrator()).thenReturn(false, true);
        clearInvocations(current);

        var hidden = directoryService.versions(original.getId());
        assertEquals(2, hidden.size());
        assertTrue(hidden.stream().noneMatch(version -> version.getModel().contains("return true;")));
        verify(current).isAdministrator();
        var visible = directoryService.versions(original.getId());
        assertTrue(visible.stream().allMatch(version -> version.getModel().contains("return true;")));
        verify(current, times(2)).isAdministrator();
    }

    @Test
    void instanceOpinionsRespectTheEntryPointWithoutCheckingIdentityForEachEvent() {
        when(provider.approvalViewKey()).thenReturn("approval:publishedBill");
        publish(FlowRulesTests.MODEL);
        when(provider.approvalViewKey()).thenReturn("approval:updated");
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        when(current.getOrgId()).thenReturn(11L);
        when(current.isAdministrator()).thenReturn(false, true);
        clearInvocations(current);

        var ordinary = runtime.detail(id);
        assertNull(ordinary.getApprovalViewKey());
        assertTrue(ordinary.getLogs().size() > 1);
        assertTrue(ordinary.getLogs().stream().allMatch(event -> event.getOpinion() == null));
        assertTrue(ordinary.getTasks().stream().allMatch(task -> task.getOpinion() == null));
        verify(current).isAdministrator();
        var administrator = runtime.detail(id);
        assertNull(administrator.getApprovalViewKey());
        assertTrue(administrator.getLogs().stream().anyMatch(event -> "同意（自动审批）".equals(event.getOpinion())));
        assertTrue(administrator.getTasks().stream().allMatch(task -> task.getOpinion() == null));
        var personal = runtime.personalDetail(id);
        assertEquals("approval:publishedBill", personal.getApprovalViewKey());
        assertTrue(personal.getLogs().stream().anyMatch(event -> "同意（自动审批）".equals(event.getOpinion())));
        assertTrue(personal.getTasks().stream().anyMatch(task -> "同意（自动审批）".equals(task.getOpinion())));
        verify(current, times(2)).isAdministrator();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void instanceDetailKeepsTasksAndLogsInTheAuthorizationSnapshot(boolean personal) {
        publish(FlowRulesTests.MODEL.replace("\"101\",\"102\",\"103\"", "\"102\""));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var task = tasks(id).getFirst();
        actor.set(102L);
        // 在通过详情鉴权后、读取任务和日志前，使用另一条连接提交改派。
        when(provider.visibleNumbers(any())).thenAnswer(call -> {
            try (var executor = Executors.newSingleThreadExecutor()) {
                executor.submit(() -> database.transaction.executeWithoutResult(status -> {
                    database.jdbc.execute("SET LOCAL lock_timeout = '5s'");
                    commands.reassign(new TaskReassignForm(task.getId(), task.getVersion(), 103L, "改派后可见的理由"));
                })).get(10, TimeUnit.SECONDS);
            }
            return Map.of();
        }).thenReturn(Map.of());

        var original = personal ? runtime.personalDetail(id) : runtime.detail(id);
        assertEquals(102L, original.getTasks().getFirst().getAssigneeId());
        assertTrue(original.getLogs().stream().noneMatch(event -> "改派".equals(event.getAction())));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> runtime.personalDetail(id)).getCode());
        var latest = runtime.detail(id);
        assertEquals(103L, latest.getTasks().getFirst().getAssigneeId());
        assertTrue(latest.getLogs().stream().anyMatch(event -> "改派".equals(event.getAction()) && event.getOpinion().contains("改派后可见的理由")));
    }

    @Test
    void currentNumberSearchPreservesOriginalReferencesAndWorkflowScope() {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        String original = "OLD-" + business;
        String updated = "NEW-" + business;
        Long id = database.transaction.execute(status -> submissions.submit(request(original)));
        advance(id);
        when(provider.findVisibleIdsByNumber(updated, 1001)).thenReturn(List.of(document));
        when(provider.visibleNumbers(any())).thenReturn(Map.of(document, updated));
        when(members.availableOrgIds(101L)).thenReturn(List.of(11L));
        var form = new FlowPageForm();
        form.setKeyword(" " + updated + " ");
        form.setTab("STARTED");
        var instance = runtime.instances(form).getRecords().getFirst();
        assertEquals(id, instance.getId());
        assertEquals(original, instance.getNumber());
        assertEquals(updated, instance.getCurrentNumber());
        assertEquals(id, runtime.personal(form).getRecords().getFirst().getInstanceId());
        assertEquals(updated, runtime.monitor(form).getRecords().getFirst().getCurrentNumber());
        var detail = runtime.detail(id);
        assertEquals(2, FlowRules.read(detail.getModel()).path("schemaVersion").intValue());
        assertEquals(original, detail.getNumber());
        assertEquals(updated, detail.getCurrentNumber());
        var logs = runtime.logs(form).getRecords();
        assertTrue(!logs.isEmpty());
        for (var log : logs) {
            assertEquals(id, log.getInstanceId());
            assertEquals(business, log.getBusinessType());
            assertEquals(document, log.getBusinessId());
            assertEquals(original, log.getNumber());
            assertEquals(updated, log.getCurrentNumber());
        }
        clearInvocations(provider);
        var messages = runtime.notices(form).getRecords();
        assertEquals(2, messages.size());
        verify(provider).visibleNumbers(java.util.Set.of(document));
        for (var message : messages) {
            assertEquals(id, message.getInstanceId());
            assertEquals(business, message.getBusinessType());
            assertEquals(document, message.getBusinessId());
            assertEquals(original, message.getNumber());
            assertEquals(updated, message.getCurrentNumber());
        }
        // 可以读取单据当前编号也不能越过工作流的组织范围。
        when(current.isAdministrator()).thenReturn(false);
        when(current.getOrgId()).thenReturn(12L);
        assertTrue(runtime.logs(form).getRecords().isEmpty());
        assertTrue(runtime.notices(form).getRecords().isEmpty());
        when(current.getOrgId()).thenReturn(11L);
        // 原单权限撤销后，历史快照仍可按原授权查找，新编号不再用于查询或出站。
        when(provider.findVisibleIdsByNumber(updated, 1001)).thenReturn(List.of());
        when(provider.visibleNumbers(any())).thenReturn(Map.of());
        assertTrue(runtime.logs(form).getRecords().isEmpty());
        form.setKeyword(original);
        var previous = runtime.logs(form).getRecords().getFirst();
        assertEquals(original, previous.getNumber());
        assertEquals(null, previous.getCurrentNumber());
    }

    @Test
    void instanceAndEventSearchTreatLikeCharactersAsLiteralText() {
        publish(FlowRulesTests.MODEL);
        String number = business + "%_\\23";
        Long id = database.transaction.execute(status -> submissions.submit(request(number)));
        when(members.availableOrgIds(101L)).thenReturn(List.of(11L));
        var form = new FlowPageForm();
        form.setTab("STARTED");
        form.setInstanceId(id);
        form.setKeyword(" " + number + " ");
        assertEquals(id, runtime.instances(form).getRecords().getFirst().getId());
        assertEquals(id, runtime.personal(form).getRecords().getFirst().getInstanceId());
        assertEquals(id, runtime.logs(form).getRecords().getFirst().getInstanceId());
        // 这两种模式按 SQL 通配符都能匹配该单据，按原文都不应命中。
        for (String keyword : List.of(business + "%23", business + "__")) {
            form.setKeyword(keyword);
            assertTrue(runtime.instances(form).getRecords().isEmpty());
            assertTrue(runtime.personal(form).getRecords().isEmpty());
            assertTrue(runtime.logs(form).getRecords().isEmpty());
        }
        database.transaction.executeWithoutResult(status -> commands.withdraw(withdrawal(id, instances.selectById(id).getVersion())));
        assertTrue(runtime.history(form).getRecords().isEmpty());
        form.setKeyword(number);
        assertEquals(id, runtime.history(form).getRecords().getFirst().getId());
    }

    @Test
    void onlyCurrentSeatsReceiveActionableRemindersAndStaleReceiptsAreIgnored() {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var entries = notices.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NoticeEntity>()
                .eq(NoticeEntity::getInstanceId, id).orderByAsc(NoticeEntity::getRecipientId));
        assertEquals(2, entries.size());
        // 只扫描本轮的提醒。第一条在首票前投递，第二条待首票决出结果后再投递。
        var first = entries.getFirst();
        var sent = deliver(List.of(first));
        var original = tasks(id).getFirst();
        assertEquals(1, sent.size());
        assertEquals(id.toString(), sent.getFirst().resourceId());
        assertEquals(original.getId().toString(), sent.getFirst().actionPayload());
        database.transaction.executeWithoutResult(status -> commands.noticeFailure(first));
        assertEquals("SENT", notices.selectById(first.getId()).getStatus());

        actor.set(original.getAssigneeId());
        database.transaction.executeWithoutResult(status -> commands.complete(approval(original.getId(), original.getVersion())));
        assertTrue(deliver(List.of(entries.getLast())).isEmpty());
        assertEquals("CANCELLED", notices.selectById(entries.getLast().getId()).getStatus());
    }

    @Test
    void applicantDeletionDoesNotBlockApprovalOrDeliverToAFormerMember() {
        publish(FlowRulesTests.MODEL.replace("\"mode\":\"RATIO\"", "\"mode\":\"FIRST\",\"leaveMessage\":\"复核结束\""));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var seat = tasks(id).getFirst();
        when(users.require(101L)).thenThrow(new BizException(ResultEnum.NOT_FOUND));
        when(members.resolveMembers(11L, java.util.Set.of(101L), java.util.Set.of(), false)).thenReturn(List.of());
        actor.set(seat.getAssigneeId());
        database.transaction.executeWithoutResult(status -> commands.complete(approval(seat.getId(), seat.getVersion())));
        assertEquals("APPROVED", advance(id).getOutcome());
        verify(provider).completed(document, id, WorkflowBusiness.Outcome.APPROVED);
        var batch = notices.selectList(new LambdaQueryWrapper<NoticeEntity>().eq(NoticeEntity::getInstanceId, id)
                .eq(NoticeEntity::getRecipientId, 101L).orderByAsc(NoticeEntity::getId));
        assertEquals(List.of("复核结束", "已完成会审", "流程审批通过"), batch.stream().map(NoticeEntity::getMessage).toList());
        assertTrue(batch.stream().allMatch(entry -> "用户101".equals(entry.getRecipientName())));
        assertTrue(deliver(batch).isEmpty());
        assertTrue(notices.selectByIds(batch.stream().map(NoticeEntity::getId).toList()).stream().allMatch(entry -> "CANCELLED".equals(entry.getStatus())));
    }

    @Test
    void completionWaitingForReassignmentMustReadTheCurrentOwner() throws Exception {
        publish(FlowRulesTests.MODEL.replace("\"101\",\"102\",\"103\"", "\"102\""));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var seat = tasks(id).getFirst();
        database.verifyContention(() -> commands.reassign(new TaskReassignForm(seat.getId(), seat.getVersion(), 103L, "调整办理人")), () -> {
            actor.set(102L);
            var denial = assertThrows(BizException.class, () -> commands.complete(approval(seat.getId(), seat.getVersion())));
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), denial.getCode());
        });
        assertEquals(103L, tasks.selectById(seat.getId()).getAssigneeId());
        assertEquals("TODO", tasks.selectById(seat.getId()).getStatus());
    }

    @Test
    void reassigningBackToTheSamePersonOnlyDeliversTheLatestReminder() {
        publish(FlowRulesTests.MODEL.replace("\"101\",\"102\",\"103\"", "\"102\""));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var task = tasks(id).getFirst();
        var original = waitingReminder(task);
        database.transaction.executeWithoutResult(status -> commands.reassign(new TaskReassignForm(task.getId(), task.getVersion(), 103L, "首次改派")));
        var replacement = waitingReminder(task);
        database.transaction.executeWithoutResult(status -> {
            replacement.setStatus("FAILED");
            replacement.setAttempts(6);
            assertEquals(1, notices.updateById(replacement));
        });
        database.transaction.executeWithoutResult(status -> commands.reassign(new TaskReassignForm(task.getId(), tasks.selectById(task.getId()).getVersion(), 102L, "恢复原办理人")));
        var active = waitingReminder(task);
        assertEquals("CANCELLED", notices.selectById(original.getId()).getStatus());
        assertEquals("CANCELLED", notices.selectById(replacement.getId()).getStatus());
        // 提前取出的旧批次也不能再向原办理人发送，只有重新改派产生的新提醒生效。
        var sent = deliver(List.of(original, active));
        assertEquals(1, sent.size());
        assertEquals("notice:" + active.getId(), sent.getFirst().idempotencyKey());
        assertEquals("SENT", notices.selectById(active.getId()).getStatus());
    }

    private NoticeEntity waitingReminder(TaskEntity task) {
        return notices.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NoticeEntity>()
                .eq(NoticeEntity::getTaskId, task.getId()).eq(NoticeEntity::getStatus, "WAITING"));
    }

    private WorkflowWorkerService worker(List<NoticeEntity> batch) {
        var queue = mock(NoticeMapper.class);
        when(queue.selectList(any())).thenReturn(batch);
        return worker(instances, queue, null);
    }

    private WorkflowWorkerService scanningWorker(ScriptRunner scripts) {
        // 在调度器生成的真实查询上只追加本用例的业务范围，避免接管其他测试尚未处理的工作。
        var candidates = mock(InstanceMapper.class);
        when(candidates.selectList(any())).thenAnswer(call -> instances.selectList(call.<LambdaQueryWrapper<InstanceEntity>>getArgument(0).eq(InstanceEntity::getBusinessType, business)));
        var queue = mock(NoticeMapper.class);
        when(queue.selectList(any())).thenAnswer(call -> notices.selectList(call.<LambdaQueryWrapper<NoticeEntity>>getArgument(0).eq(NoticeEntity::getBusinessType, business)));
        return worker(candidates, queue, scripts);
    }

    private WorkflowWorkerService worker(InstanceMapper candidates, NoticeMapper queue, ScriptRunner scripts) {
        // 调度器本身没有事务。使用生产事务注解，确保每个步骤、每条投递与失败登记各自生效。
        var proxy = new ProxyFactory(commands);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(database.transaction.getTransactionManager(), new AnnotationTransactionAttributeSource(false)));
        return new WorkflowWorkerService(candidates, tasks, queue, (RuntimeTxService) proxy.getProxy(), writer, scripts);
    }

    private List<InboxNotificationCommand> deliver(List<NoticeEntity> batch) {
        var sent = new java.util.ArrayList<InboxNotificationCommand>();
        doAnswer(call -> {
            sent.add(call.getArgument(0));
            return 1L;
        }).when(publisher).publish(any());
        worker(batch).deliver();
        return sent;
    }

    @Test
    void deliveryAndReassignmentSerializeOnTheTaskInEitherOrder() throws Exception {
        publish(FlowRulesTests.MODEL.replace("\"101\",\"102\",\"103\"", "\"102\""));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var original = tasks(id).getFirst();
        var reminder = waitingReminder(original);
        database.verifyContention(() -> commands.deliverNotice(reminder), () -> {
            // 在取通知锁前单独验证同一任务的写锁等待，防止只锁通知却允许改派抢先修改任务。
            tasks.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getId, original.getId()).last("FOR UPDATE"));
            commands.reassign(new TaskReassignForm(original.getId(), original.getVersion(), 103L, "调整办理人"));
        });
        assertEquals("SENT", notices.selectById(reminder.getId()).getStatus());
        var reassigned = tasks.selectById(original.getId());
        var obsolete = waitingReminder(reassigned);
        database.verifyContention(() -> commands.reassign(new TaskReassignForm(reassigned.getId(), reassigned.getVersion(), 102L, "恢复办理人")), () -> commands.deliverNotice(obsolete));
        assertEquals("CANCELLED", notices.selectById(obsolete.getId()).getStatus());
        verify(publisher).publish(any());
    }

    @Test
    void failedPublicationRollsBackBeforeRetryAndTheBatchContinues() {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var seats = tasks(id);
        var first = waitingReminder(seats.getFirst());
        var second = waitingReminder(seats.getLast());
        doAnswer(call -> {
            // 用临时写入模拟站内发布过程中已经执行的本地写操作，异常退出必须一并回滚。
            var pending = notices.selectById(first.getId());
            pending.setMessage("应当回滚的写入");
            assertEquals(1, notices.updateById(pending));
            throw new IllegalStateException("站内消息发布失败");
        }).doReturn(1L).when(publisher).publish(any());
        worker(List.of(first, second)).deliver();
        var retry = notices.selectById(first.getId());
        assertEquals(first.getMessage(), retry.getMessage());
        assertEquals("WAITING", retry.getStatus());
        assertEquals(1, retry.getAttempts());
        assertTrue(retry.getNextTime().isAfter(first.getNextTime()));
        assertEquals("SENT", notices.selectById(second.getId()).getStatus());
    }

    @Test
    void concurrentApplicantNoticeDeliveryPublishesOnceWithoutATask() throws Exception {
        publish(FlowRulesTests.MODEL.replace("\"mode\":", "\"enterMessage\":\"正在审批\",\"mode\":"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var reminder = notices.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NoticeEntity>()
                .eq(NoticeEntity::getInstanceId, id).isNull(NoticeEntity::getTaskId));
        database.verifyContention(() -> commands.deliverNotice(reminder), () -> commands.deliverNotice(reminder));
        verify(publisher).publish(any());
        assertEquals("SENT", notices.selectById(reminder.getId()).getStatus());
    }

    @Test
    void noticeTemplatesFreezeEachStageAndCheckTheReleaseBeforeReadingValues() {
        publish("""
                {"variables":[{"key":"count","type":"NUMBER","source":"days","allowNotice":true},
                              {"key":"note","type":"TEXT","allowNotice":true}],
                 "nodes":[{"x":0,"y":0,"id":"start","type":"start","name":"开始"},
                          {"x":0,"y":100,"id":"edit","type":"manual","name":"核对","userIds":["102"],"output":"note",
                           "enterMessageTemplate":true,"enterMessage":"请假${count}天，核对结果${note}",
                           "leaveMessageTemplate":true,"leaveMessage":"核对结果${note}"},
                          {"x":0,"y":200,"id":"review","type":"approval","name":"审批","userIds":["101"]},
                          {"x":0,"y":300,"id":"copy","type":"message","name":"抄送","userIds":["103"],
                           "messageTemplate":true,"message":"抄送${note}"},
                          {"x":0,"y":400,"id":"end","type":"end","name":"结束"}],
                 "edges":[{"id":"first","source":"start","target":"edit"},{"id":"next","source":"edit","target":"review"},
                          {"id":"after","source":"review","target":"copy"},{"id":"last","source":"copy","target":"end"}]}
                """);
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        var stage = advance(id);
        var task = tasks(id).getFirst();
        actor.set(102L);
        var complete = new TaskCompleteForm(task.getId(), task.getVersion(), UUID.randomUUID().toString(), true, "已核实${count}");
        database.transaction.executeWithoutResult(status -> designs.authorize(new ReleaseAuthorizationForm(stage.getReleaseId(), 0, false, "暂停变量通知")));
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> commands.complete(complete)));
        assertEquals("TODO", tasks.selectById(task.getId()).getStatus());
        database.transaction.executeWithoutResult(status -> designs.authorize(new ReleaseAuthorizationForm(stage.getReleaseId(), 1, true, "确认收件人")));
        database.transaction.executeWithoutResult(status -> commands.complete(complete));
        assertEquals("APPROVED", advance(id).getOutcome());
        // 留到流程结束后才实际投递，进入通知不应读到人工节点处理后的值。抄送人没有原单权限。
        var batch = notices.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NoticeEntity>()
                .eq(NoticeEntity::getInstanceId, id).isNull(NoticeEntity::getTaskId).orderByAsc(NoticeEntity::getId));
        var sent = deliver(batch);
        assertEquals("请假4天，核对结果未填写", sent.get(0).content());
        assertEquals("核对结果已核实${count}", sent.get(1).content());
        assertEquals("抄送已核实${count}", sent.get(2).content());
        assertEquals(List.of(103L), sent.get(2).recipientUserIds());
        assertNull(sent.get(2).resourceType());
        assertNull(sent.get(2).resourceId());
    }

    @Test
    void retryChecksManagerScopeBeforeVersionAndDoesNotRepublishExpiredReminders() {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var entry = waitingReminder(tasks(id).getFirst());
        var outdated = new InterventionForm(entry.getId(), entry.getVersion(), "重新投递");
        database.transaction.executeWithoutResult(status -> {
            entry.setCreateTime(entry.getCreateTime().minusDays(181));
            entry.setStatus("FAILED");
            entry.setAttempts(6);
            assertEquals(1, notices.updateById(entry));
        });
        when(current.isAdministrator()).thenReturn(false);
        when(current.getOrgId()).thenReturn(12L);
        var denied = assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> commands.retry(outdated)));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), denied.getCode());
        when(current.getOrgId()).thenReturn(11L);
        var retry = new InterventionForm(entry.getId(), notices.selectById(entry.getId()).getVersion(), "重新投递");
        database.transaction.executeWithoutResult(status -> commands.retry(retry));
        assertTrue(deliver(List.of(notices.selectById(entry.getId()))).isEmpty());
        assertEquals("CANCELLED", notices.selectById(entry.getId()).getStatus());
    }

    @Test
    void sharedMaterialsRequireParticipationInAtLeastOneReferencingRound() {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long first = database.transaction.execute(status -> submissions.submit(request()));
        var stage = advance(first);
        database.transaction.executeWithoutResult(status -> commands.withdraw(withdrawal(first, stage.getVersion())));
        Long second = database.transaction.execute(status -> submissions.submit(request()));
        advance(second);
        var rounds = List.of(first, second);
        when(members.availableOrgIds(101L)).thenReturn(List.of(11L));
        assertTrue(submissions.canReadAny(business, document, List.of(first)));
        actor.set(102L);
        when(members.availableOrgIds(102L)).thenReturn(List.of(11L));
        // 旧轮已撤回，只有新轮保留本人的有效任务。共用材料可读，旧轮专用材料不可读。
        assertTrue(submissions.canReadAny(business, document, rounds));
        verify(members).availableOrgIds(102L);
        assertFalse(submissions.canReadAny(business, document, List.of(first)));
        assertFalse(submissions.canReadAny(business, document, List.of()));
        assertFalse(submissions.canReadAny(business + ".other", document, rounds));
        assertFalse(submissions.canReadAny(business, document + 1, rounds));
        when(members.availableOrgIds(102L)).thenReturn(List.of(12L));
        assertFalse(submissions.canReadAny(business, document, rounds));
        actor.set(104L);
        when(members.availableOrgIds(104L)).thenReturn(List.of(11L));
        assertFalse(submissions.canReadAny(business, document, rounds));
    }

    @Test
    void lossOfAssignmentRevokesTaskAndMaterials() {
        publish(FlowRulesTests.MODEL);
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        actor.set(102L);
        when(members.availableOrgIds(102L)).thenReturn(List.of(11L));
        assertTrue(submissions.canReadAny(business, document, List.of(id)));
        when(members.availableOrgIds(102L)).thenReturn(List.of());
        when(members.resolveMembers(11L, java.util.Set.of(102L), java.util.Set.of(), false)).thenReturn(List.of());
        assertFalse(submissions.canReadAny(business, document, List.of(id)));
        assertThrows(BizException.class, () -> submissions.snapshot(business, document, id));
        var seat = tasks(id).get(1);
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> commands.complete(approval(seat.getId(), seat.getVersion()))));
    }

    private InstanceEntity pendingScript() {
        publish("""
                {"nodes":[{"x":0,"y":0,"id":"start","type":"start","name":"开始"},
                          {"x":0,"y":100,"id":"compute","type":"script","name":"计算","script":"return true;"},
                          {"x":0,"y":200,"id":"review","type":"approval","name":"审批","userIds":["102"]},
                          {"x":0,"y":300,"id":"end","type":"end","name":"结束"}],
                 "edges":[{"id":"first","source":"start","target":"compute"},{"id":"next","source":"compute","target":"review"},{"id":"last","source":"review","target":"end"}]}
                """);
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        database.transaction.executeWithoutResult(status -> commands.progress(instances.selectById(id), null));
        return database.transaction.execute(status -> commands.progress(instances.selectById(id), null));
    }

    @Test
    void competingWorkersClaimOnceAndExpiredScriptCannotCommitOrSuspendAfterTakeover() throws Exception {
        var pending = pendingScript();
        Long id = pending.getId();
        database.verifyContention(() -> assertNotNull(commands.claimScript(pending)), () -> assertNull(commands.claimScript(pending)));
        var old = instances.selectById(id);
        assertNotNull(old.getScriptClaimUntil());
        assertEquals(pending.getVersion() + 1, old.getVersion());
        var scripts = mock(ScriptRunner.class);
        var scanner = spy(scanningWorker(scripts));
        scanner.advancePending();
        verify(scanner, never()).advance(any());
        scanner.advance(old);
        verifyNoInteractions(scripts);

        // 模拟领取进程退出，直接推进数据库中的到期时间，不依赖测试线程休眠。
        assertEquals(1, database.jdbc.update("UPDATE t_workflow_instance SET script_claim_until = clock_timestamp() - interval '1 second' WHERE id = ?", id));
        database.transaction.executeWithoutResult(status -> {
            assertNull(commands.progress(old, true));
            commands.failure(old, "过期失败");
        });
        assertEquals(old.getVersion(), instances.selectById(id).getVersion());
        when(scripts.evaluate(any(), any())).thenAnswer(call -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            var replacement = instances.selectById(id);
            assertEquals(old.getVersion() + 1, replacement.getVersion());
            database.transaction.executeWithoutResult(status -> {
                assertNull(commands.progress(old, true));
                commands.failure(old, "迟到失败");
            });
            return true;
        });
        scanner.advancePending();
        verify(scripts).evaluate("return true;", old.getVariables());
        var waiting = instances.selectById(id);
        assertEquals("RUNNING", waiting.getStatus());
        assertEquals("review", waiting.getCurrentNodeId());
        assertNull(waiting.getScriptClaimUntil());
        assertEquals(1, tasks(id).size());
        assertEquals(1L, runtime.detail(id).getLogs().stream().filter(item -> "脚本执行成功".equals(item.getAction())).count());
    }

    @Test
    void noticePollSkipsLockedRowsAndPublishesEachReminderOnce() throws Exception {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var first = waitingReminder(tasks(id).getFirst());
        var second = waitingReminder(tasks(id).getLast());
        var scanner = scanningWorker(null);
        database.verifyContention(() -> database.jdbc.queryForObject("SELECT id FROM t_workflow_notice WHERE id = ? FOR UPDATE", Long.class, first.getId()), () -> {
            scanner.deliver();
            assertEquals("WAITING", notices.selectById(first.getId()).getStatus());
            assertEquals("SENT", notices.selectById(second.getId()).getStatus());
            // 直接投递才应等待首条消息锁，之前的轮询必须已经完成同批的可用记录。
            commands.deliverNotice(first);
        });
        scanner.deliver();
        assertEquals("SENT", notices.selectById(first.getId()).getStatus());
        verify(publisher, times(2)).publish(any());
    }

    @Test
    void suspendedAndWithdrawnScriptsLoseTheirClaimsImmediately() {
        var pending = pendingScript();
        Long id = pending.getId();
        var first = database.transaction.execute(status -> commands.claimScript(pending));
        database.transaction.executeWithoutResult(status -> commands.manage(new InterventionForm(id, first.getVersion(), "暂停计算"), "suspend"));
        var paused = instances.selectById(id);
        assertNull(paused.getScriptClaimUntil());
        assertNull(database.transaction.execute(status -> commands.progress(first, true)));
        database.transaction.executeWithoutResult(status -> commands.manage(new InterventionForm(id, paused.getVersion(), "立即恢复"), "resume"));
        var second = database.transaction.execute(status -> commands.claimScript(instances.selectById(id)));
        assertNotNull(second);
        database.transaction.executeWithoutResult(status -> commands.withdraw(withdrawal(id, second.getVersion())));
        database.transaction.executeWithoutResult(status -> {
            assertNull(commands.progress(second, true));
            commands.failure(second, "撤回后超时");
        });
        assertEquals("WITHDRAWN", instances.selectById(id).getOutcome());
        assertNull(instances.selectById(id).getScriptClaimUntil());
        assertTrue(tasks(id).isEmpty());
    }

    @Test
    void failedStepRollsBackAndOnlyOneWorkerPublishesItsTasksAndNotices() throws Exception {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        database.transaction.executeWithoutResult(status -> commands.progress(instances.selectById(id), null));
        var review = database.transaction.execute(status -> commands.progress(instances.selectById(id), null));
        database.transaction.executeWithoutResult(status -> {
            commands.progress(review, null);
            assertEquals(2, tasks(id).size());
            status.setRollbackOnly();
        });
        assertTrue(tasks(id).isEmpty());
        assertEquals(review.getVersion(), instances.selectById(id).getVersion());
        database.verifyContention(() -> assertNotNull(commands.progress(review, null)), () -> assertNull(commands.progress(review, null)));
        assertEquals(2, tasks(id).size());
        assertEquals(2L, notices.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NoticeEntity>().eq(NoticeEntity::getInstanceId, id)));
        database.transaction.executeWithoutResult(status -> commands.failure(review, "其他工作者迟到的异常"));
        assertEquals("RUNNING", instances.selectById(id).getStatus());
    }

    @Test
    void withdrawingVersionGrantRejectsNewRequestsAndLateAutomation() {
        publish(FlowRulesTests.MODEL.replace("\"type\":\"message\"", "\"type\":\"script\",\"script\":\"return true;\""));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        var stage = advance(id);
        var seat = tasks(id).get(1);
        actor.set(102L);
        database.transaction.executeWithoutResult(status -> commands.complete(approval(seat.getId(), seat.getVersion())));
        database.transaction.executeWithoutResult(status -> commands.progress(instances.selectById(id), null));
        var observed = database.transaction.execute(status -> commands.claimScript(instances.selectById(id)));
        assertEquals("long", observed.getCurrentNodeId());
        var revoke = new ReleaseAuthorizationForm(stage.getReleaseId(), 0, false, "暂停自动执行");
        database.transaction.executeWithoutResult(status -> designs.authorize(revoke));
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> commands.progress(observed, true)));
        var second = new WorkflowSubmission.Command(business, document + 1, "APP002", 11L, 101L, UUID.randomUUID(), "second", "{}", Map.of("days", "2"));
        assertThrows(BizException.class, () -> database.transaction.execute(status -> submissions.submit(second)));
        var grant = new ReleaseAuthorizationForm(stage.getReleaseId(), 1, true, "已复核");
        database.transaction.executeWithoutResult(status -> designs.authorize(grant));
        database.transaction.executeWithoutResult(status -> commands.progress(observed, true));
        assertEquals("APPROVED", advance(id).getOutcome());
    }

    private String expenseModel() {
        when(provider.conditionFields()).thenReturn(Map.of("days", FieldType.NUMBER, "documentId", FieldType.TEXT));
        var input = new Parameter("travelId", "出差申请ID", FieldType.TEXT, true);
        var output = new Parameter("expenseId", "报销单ID", FieldType.TEXT, true);
        when(provider.services()).thenReturn(List.of(new BusinessService("createExpense", "生成差旅报销草稿", List.of(input), output, true, true)));
        return """
                {"schemaVersion":2,"variables":[{"key":"sourceId","type":"TEXT","source":"documentId"},{"key":"resultId","type":"TEXT"}],
                 "nodes":[{"x":0,"y":0,"id":"start","type":"start","name":"开始"},
                          {"x":0,"y":100,"id":"review","type":"approval","name":"审批","userIds":["102"]},
                          {"x":0,"y":200,"id":"create","type":"service","name":"生成报销单","service":"%s:createExpense",
                           "serviceInputs":{"travelId":{"variable":"sourceId"}},"serviceOutput":"resultId"},
                          {"x":0,"y":300,"id":"check","type":"approval","name":"复核","userIds":["103"]},
                          {"x":0,"y":400,"id":"end","type":"end","name":"结束"}],
                 "edges":[{"id":"first","source":"start","target":"review"},
                          {"id":"short","source":"review","target":"create","priority":1,"condition":{"logic":"AND","rules":[{"field":"days","operator":"LT","value":"3"}]}},
                          {"id":"other","source":"review","target":"end","isDefault":true},
                          {"id":"created","source":"create","target":"check","priority":1,"condition":{"logic":"AND","rules":[{"field":"resultId","operator":"EQ","value":"9007199254740993"}]}},
                          {"id":"fallback","source":"create","target":"end","isDefault":true},
                          {"id":"last","source":"check","target":"end"}]}
                """.formatted(business);
    }

    private Long approveExpenseRequest(String days) {
        publish(expenseModel());
        var input = new WorkflowSubmission.Command(business, document, "APP001", 11L, 101L, UUID.randomUUID(), "digest", "{}",
                Map.of("days", days, "documentId", document.toString()));
        Long id = database.transaction.execute(status -> submissions.submit(input));
        advance(id);
        var task = tasks(id).getFirst();
        actor.set(102L);
        database.transaction.executeWithoutResult(status -> commands.complete(approval(task.getId(), task.getVersion())));
        return id;
    }

    private void suspendAndResume(InstanceEntity pending, String reason) {
        database.transaction.executeWithoutResult(status -> commands.failure(pending, reason));
        var suspended = instances.selectById(pending.getId());
        assertEquals("SUSPENDED", suspended.getStatus());
        actor.set(101L);
        database.transaction.executeWithoutResult(status -> commands.manage(new InterventionForm(suspended.getId(), suspended.getVersion(), "重新执行"), "resume"));
    }

    private WorkflowInstallation.Installed install(int previous, int version, String source, Long bindingId, Integer revision) {
        return install(previous, version, source, new Route(business, "总部方案", "ALL", null, false, 100, null, bindingId, revision));
    }

    private WorkflowInstallation.Installed install(int previous, int version, String source, Route route) {
        var model = FlowGraph.draftModel(source);
        var plan = new Plan(business, "差旅审批", business, model, previous, version, new FlowGraph(provider, model).publication());
        var settings = new Settings(List.of(), List.of(route), List.of(), FlowGraph.restricted(model) ? List.of(business) : List.of());
        installation.lock(Set.of(business), Set.of(business));
        return installation.install(List.of(plan), settings).getFirst();
    }

    @Test
    void reuseRecordsCurrentOrganizationPathWithoutRewritingTheBindingSnapshot() {
        var original = orgs.requireAvailable(11L);
        when(orgs.findByIds(Set.of(11L))).thenReturn(Map.of(11L, original));
        var route = new Route(business, "部门方案", "ORG", 11L, false, 100, null, null, null);
        database.transaction.executeWithoutResult(status -> install(0, 1, FlowRulesTests.MODEL, route));
        var query = new FlowPageForm();
        query.setBusinessType(business);
        var active = directoryService.bindings(query).getRecords().getFirst();
        var renamed = new OrgReference(11L, 10L, "org", "财务部", "root/org", "总公司/财务部", "DEPT", true, false);
        when(orgs.requireAvailable(11L)).thenReturn(renamed);
        when(orgs.findByIds(Set.of(11L))).thenReturn(Map.of(11L, renamed));
        var reuse = new Route(business, "部门方案", "ORG", 11L, false, 100, null, active.getId(), active.getVersion());
        var result = database.transaction.execute(status -> install(1, 1, FlowRulesTests.MODEL, reuse));
        assertTrue(result.details().stream().anyMatch(line -> line.contains("保持启用") && line.contains("总公司/财务部本级")));
        var snapshot = directoryService.bindings(query).getRecords().getFirst();
        assertEquals(active.getVersion(), snapshot.getVersion());
        assertEquals(original.name(), snapshot.getOrgName());
    }

    @Test
    void installationSwitchIsAtomicForSubmissionAndPreservesInFlightReleasesAndHistory() throws Exception {
        var original = FlowRulesTests.MODEL;
        var changed = original.replace("部门会审", "差旅会审");
        assertThrows(IllegalStateException.class, () -> installation.lock(Set.of(business), Set.of(business)));
        assertThrows(IllegalStateException.class, () -> installation.install(List.of(), null));
        database.transaction.executeWithoutResult(status -> install(0, 1, original, null, null));
        Long first = database.transaction.execute(status -> submissions.submit(request()));
        var instance = instances.selectById(first);
        var id = instance.getBindingId();
        var revision = directoryService.binding(id).getVersion();
        var history = new BindingHistoryForm();
        history.setBindingId(id);
        history.setPageSize(10);
        // 最后一步失败时，版本、当前适用方案和每条启停历史均随外层业务事务回滚。
        assertThrows(IllegalStateException.class, () -> database.transaction.executeWithoutResult(status -> {
            install(1, 2, changed, id, revision);
            throw new IllegalStateException("安装记录写入失败");
        }));
        assertEquals(1, delivery.catalog(Set.of(business)).size());
        assertEquals(2L, directoryService.bindingHistory(history).getTotal());
        assertEquals(instance.getReleaseId(), directoryService.binding(id).getReleaseId());
        database.verifyContention(() -> install(1, 2, changed, id, revision), () -> {
            var next = submissions.submit(new WorkflowSubmission.Command(business, document + 1, "APP002", 11L, 101L,
                    UUID.randomUUID(), "new", "{}", Map.of("days", "4")));
            assertEquals(2, instances.selectById(next).getPublishedVersion());
        });
        assertEquals("部门会审", advance(first).getCurrentNodeName());
        assertEquals(instance.getReleaseId(), instances.selectById(first).getReleaseId());
        var active = directoryService.binding(id);
        assertTrue(active.getEnabled());
        assertEquals(2, active.getPublishedVersion());
        var reused = database.transaction.execute(status -> install(2, 2, changed, id, active.getVersion()));
        assertTrue(reused.details().stream().anyMatch(line -> line.contains("保持启用") && line.contains("全部组织")));
        assertEquals(2, delivery.catalog(Set.of(business)).size());
        assertEquals(List.of("ENABLE", "EDIT", "DISABLE", "ENABLE", "CREATE"),
                directoryService.bindingHistory(history).getRecords().stream().map(item -> item.getOperation()).toList());
        database.verifyContention(() -> installation.lock(Set.of(business), Set.of(business)),
                () -> designs.enable(new BindingEnableForm(id, active.getVersion(), false)));
        assertFalse(directoryService.binding(id).getEnabled());
    }

    @Test
    void installationCannotRestoreAnUnchangedReleaseGrantOrPublishAStaleBusinessSnapshot() {
        var model = FlowRulesTests.MODEL.replace("\"message\":\"已完成会审\"", "\"message\":\"已完成会审\",\"messageTemplate\":true");
        assertTrue(FlowGraph.restricted(model));
        when(provider.revision()).thenReturn("1");
        database.transaction.executeWithoutResult(status -> install(0, 1, model, null, null));
        var query = new FlowPageForm();
        query.setBusinessType(business);
        var active = directoryService.bindings(query).getRecords().getFirst();
        var id = active.getId();
        database.transaction.executeWithoutResult(status -> designs.authorize(new ReleaseAuthorizationForm(active.getReleaseId(), 0, false, "暂时收回")));
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> install(1, 1, model, id, active.getVersion())));
        assertFalse(directoryService.binding(id).getAutomationAuthorized());
        var candidate = FlowGraph.draftModel(model);
        var stale = new Plan(business, "差旅审批", business, candidate, 1, 2, new FlowGraph(provider, candidate).publication());
        when(provider.revision()).thenReturn("2");
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> {
            installation.lock(Set.of(business), Set.of(business));
            installation.install(List.of(stale), new Settings(List.of(), List.of(), List.of(), List.of(business)));
        }));
        assertEquals(1, delivery.catalog(Set.of(business)).size());
        assertFalse(directoryService.binding(id).getAutomationAuthorized());
    }

    @Test
    void deliveryReadsOnlyPublishedServiceKeysAndFollowsEnabledBindings() {
        String model = expenseModel().replace("\"variable\":\"sourceId\"", "\"variable\":\"documentId\"");
        var original = provider.services().getFirst();
        var rule = new BusinessService(original.code(), original.name(), original.inputs(), original.output(), true, true, "7");
        when(provider.revision()).thenReturn("1");
        when(provider.services()).thenReturn(List.of(rule));
        when(provider.releasedService(rule.code(), rule.revision())).thenReturn(rule);
        publish(model);
        var options = delivery.catalog(Set.of(business));
        assertEquals(1, options.size());
        assertEquals(business, options.getFirst().code());
        assertEquals("审批测试", options.getFirst().name());
        assertEquals(List.of("createExpense"), options.getFirst().rules());
        assertTrue(delivery.impacts(Set.of("other.target"), Set.of("createExpense")).stream().anyMatch(item -> item.contains(business) && item.contains("总部方案")));
        assertTrue(delivery.impacts(Set.of(business), Set.of()).stream().anyMatch(item -> item.contains(business)));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("UPDATE t_workflow_binding SET enabled=false WHERE business_type=?", business);
            assertTrue(delivery.impacts(Set.of(business), Set.of()).isEmpty());
            // 与所选流程无关的旧图读取失败不能阻断整个目录，实际导出时仍须严格校验所选版本。
            database.jdbc.update("UPDATE t_workflow_release SET model=? WHERE business_type=?", "{\"serviceRevision\":", business);
            assertTrue(delivery.catalog(Set.of(business)).getFirst().rules().isEmpty());
        });
    }

    @Test
    void conversionVersionIsPinnedAtPublicationAndNewSubmissionsCannotUseAChangedSource() {
        String model = expenseModel().replace("\"variable\":\"sourceId\"", "\"variable\":\"documentId\"");
        var original = provider.services().getFirst();
        var rule = new BusinessService(original.code(), original.name(), original.inputs(), original.output(), true, true, "rule-7");
        when(provider.revision()).thenReturn("1");
        when(provider.services()).thenReturn(List.of(rule));
        when(provider.releasedService(rule.code(), rule.revision())).thenReturn(rule);
        publish(model);
        var draft = FlowGraph.readModel(database.jdbc.queryForObject("SELECT model FROM t_workflow_design WHERE business_type=?", String.class, business));
        var released = FlowGraph.readModel(database.jdbc.queryForObject("SELECT model FROM t_workflow_release WHERE business_type=?", String.class, business));
        assertFalse(draft.has("businessRevision"));
        assertFalse(draft.path("nodes").get(2).has("serviceRevision"));
        assertEquals("1", released.path("businessRevision").asText());
        assertEquals("rule-7", released.path("nodes").get(2).path("serviceRevision").asText());

        actor.set(103L);
        var input = new WorkflowSubmission.Command(business, document, "APP001", 11L, 101L, UUID.randomUUID(), "digest", "{}",
                Map.of("days", "2", "documentId", document.toString()));
        Long id = database.transaction.execute(status -> submissions.submit(input));
        verify(provider).prepareServiceSubmission(document, rule);
        var task = tasks(advance(id).getId()).getFirst();

        // 新版单据发布后，不能让新的申请带着失配的转换规则进入审批。在审实例仍使用原来的定义和服务。
        var archived = mock(WorkflowBusiness.class);
        when(archived.key()).thenReturn(business);
        when(archived.revision()).thenReturn("1");
        when(archived.conditionFields()).thenReturn(Map.of("days", FieldType.NUMBER, "documentId", FieldType.TEXT));
        when(archived.releasedService(rule.code(), rule.revision())).thenReturn(rule);
        when(provider.revision()).thenReturn("2");
        when(provider.releasedBusiness("1")).thenReturn(archived);
        when(provider.services()).thenReturn(List.of());
        var second = new WorkflowSubmission.Command(business, document + 1, "APP002", 11L, 101L, UUID.randomUUID(), "second", "{}",
                Map.of("days", "2", "documentId", "24"));
        var changed = assertThrows(BizException.class, () -> database.transaction.execute(status -> submissions.submit(second)));
        assertTrue(changed.getMessage().contains("源单据版本已变化"));

        actor.set(102L);
        database.transaction.executeWithoutResult(status -> commands.complete(approval(task.getId(), task.getVersion())));
        var context = new ServiceContext(business, document, id, 11L, 102L, 101L, 103L);
        when(archived.executeBoundService(context, rule, Map.of("travelId", "23")))
                .thenThrow(new BizException(ResultEnum.PERMISSION_ERROR, "目标单权限不足")).thenReturn("9007199254740994");
        var finished = retryDeniedConversion(id);
        assertEquals("APPROVED", finished.getOutcome());
        assertEquals("9007199254740994", FlowRules.read(finished.getVariables()).path("resultId").asText());
        verify(archived, never()).prepareServiceSubmission(anyLong(), any());
        verify(archived, times(2)).executeBoundService(context, rule, Map.of("travelId", "23"));
        verify(provider, never()).executeBoundService(any(), any(), any());
    }

    private InstanceEntity retryDeniedConversion(Long id) {
        // 后台没有登录人。权限被收回时应回滚当前步骤，恢复后从该节点使用原申请人、提交人和触发人重试。
        var worker = scanningWorker(null);
        actor.set(null);
        worker.advance(instances.selectById(id));
        var suspended = instances.selectById(id);
        assertEquals("SUSPENDED", suspended.getStatus());
        assertEquals("ENTER", suspended.getPending());
        assertEquals("create", suspended.getCurrentNodeId());
        assertFalse(suspended.getReason().contains("目标单权限不足"));
        assertFalse(FlowRules.read(suspended.getVariables()).has("resultId"));
        actor.set(101L);
        database.transaction.executeWithoutResult(status -> commands.manage(new InterventionForm(id, suspended.getVersion(), "权限已恢复"), "resume"));
        actor.set(null);
        worker.advance(instances.selectById(id));
        return instances.selectById(id);
    }

    @Test
    void approvedBranchWithoutServiceDoesNotGenerateExpenseAtSharedEnd() {
        Long id = approveExpenseRequest("4");
        var finished = advance(id);
        assertEquals("APPROVED", finished.getOutcome());
        assertNull(finished.getReceipt());
        assertFalse(FlowRules.read(finished.getVariables()).has("resultId"));
        verify(provider).completed(document, id, WorkflowBusiness.Outcome.APPROVED);
        verify(provider, never()).executeService(any(), any(), any());
        verify(provider, never()).executeReleasedService(any(), any(), any(), any());
    }

    @Test
    void failedServiceResumesWithOriginalTriggerAndLaterRejectionRetainsCommittedResult() {
        Long id = approveExpenseRequest("2");
        var context = new ServiceContext(business, document, id, 11L, 102L, 101L, 101L);
        // 返回类型错误使节点推进整体回滚，恢复时沿用原触发人和原审批意见。
        when(provider.executeService(context, "createExpense", Map.of("travelId", "23"))).thenReturn(23L, "9007199254740993");
        assertThrows(BizException.class, () -> advance(id));
        var pending = instances.selectById(id);
        assertEquals("create", pending.getCurrentNodeId());
        assertEquals("ENTER", pending.getPending());
        assertFalse(FlowRules.read(pending.getVariables()).has("resultId"));
        suspendAndResume(pending, "服务执行失败");
        var reviewing = advance(id);
        assertEquals("check", reviewing.getCurrentNodeId());
        assertEquals("9007199254740993", FlowRules.read(reviewing.getVariables()).path("resultId").textValue());
        verify(provider, never()).completed(any(), any(), any());
        var check = tasks(id).getLast();
        actor.set(103L);
        var reject = new TaskCompleteForm(check.getId(), check.getVersion(), UUID.randomUUID().toString(), false, "复核未通过");
        database.transaction.executeWithoutResult(status -> commands.complete(reject));
        var rejected = advance(id);
        assertEquals("REJECTED", rejected.getOutcome());
        assertEquals("9007199254740993", FlowRules.read(rejected.getVariables()).path("resultId").textValue());
        verify(provider, times(2)).executeService(context, "createExpense", Map.of("travelId", "23"));
        verify(provider).completed(document, id, WorkflowBusiness.Outcome.REJECTED);
        assertEquals(2, tasks(id).size());
        var logs = runtime.detail(id).getLogs();
        assertEquals(1L, logs.stream().filter(item -> "同意".equals(item.getAction())).count());
        assertEquals(1L, logs.stream().filter(item -> "业务服务调用成功".equals(item.getAction())).count());
    }

    @Test
    void failedDeliveryResumesWithoutRepeatingSuccessfulServiceOrVote() {
        Long id = approveExpenseRequest("2");
        var context = new ServiceContext(business, document, id, 11L, 102L, 101L, 101L);
        when(provider.executeService(context, "createExpense", Map.of("travelId", "23"))).thenReturn("9007199254740994");
        doThrow(FlowRules.invalid("交付失败")).doNothing().when(provider).completed(document, id, WorkflowBusiness.Outcome.APPROVED);
        assertThrows(BizException.class, () -> advance(id));
        var pending = instances.selectById(id);
        assertEquals("APPROVED", pending.getPending());
        assertEquals("9007199254740994", FlowRules.read(pending.getVariables()).path("resultId").textValue());
        suspendAndResume(pending, "交付失败");
        assertEquals("APPROVED", advance(id).getOutcome());
        database.transaction.executeWithoutResult(status -> commands.progress(pending, null));
        verify(provider, times(2)).completed(document, id, WorkflowBusiness.Outcome.APPROVED);
        verify(provider).executeService(any(), any(), any());
        verify(provider, never()).executeReleasedService(any(), any(), any(), any());
        assertEquals(1, tasks(id).size());
        assertEquals(1L, runtime.detail(id).getLogs().stream().filter(item -> "同意".equals(item.getAction())).count());
    }

    @Test
    void publicServiceFromAnotherBusinessUsesFixedAndVariableInputsBeforeFirstApproval() {
        when(calculator.services()).thenReturn(List.of(new BusinessService("daysBetween", "计算日期间隔", List.of(
                new Parameter("startDate", "开始日期", FieldType.TEXT, true), new Parameter("endDate", "结束日期", FieldType.TEXT, true)),
                new Parameter("days", "相差天数", FieldType.NUMBER, true))));
        publish("""
                {"schemaVersion":2,"variables":[{"key":"toDate","type":"TEXT","defaultValue":"2026-03-08"},{"key":"interval","type":"NUMBER"}],
                 "nodes":[{"x":0,"y":0,"id":"start","type":"start","name":"开始"},
                          {"x":0,"y":100,"id":"calc","type":"service","name":"计算","service":"office.calendar:daysBetween",
                           "serviceInputs":{"startDate":{"value":"2026-03-01"},"endDate":{"variable":"toDate"}},"serviceOutput":"interval"},
                          {"x":0,"y":200,"id":"review","type":"approval","name":"审批","userIds":["102"]},
                          {"x":0,"y":300,"id":"end","type":"end","name":"结束"}],
                 "edges":[{"id":"first","source":"start","target":"calc"},
                          {"id":"next","source":"calc","target":"review","condition":{"logic":"AND","rules":[{"field":"interval","operator":"EQ","value":"7"}]}},
                          {"id":"last","source":"review","target":"end"}]}
                """);
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        var context = new ServiceContext(business, document, id, 11L, 101L, 101L, 101L);
        var dates = Map.<String, Object>of("startDate", "2026-03-01", "endDate", "2026-03-08");
        when(calculator.executeService(context, "daysBetween", dates)).thenReturn(7L);
        var stage = advance(id);
        assertEquals("review", stage.getCurrentNodeId());
        assertEquals(7, FlowRules.read(stage.getVariables()).path("interval").intValue());
        verify(calculator).executeService(context, "daysBetween", dates);
        verify(provider, never()).executeService(any(), any(), any());
    }

    @Test
    void previouslyPublishedUnqualifiedServiceRunsOnlyAtFinalDelivery() {
        String legacy = """
                {"nodes":[{"x":0,"y":0,"id":"start","type":"start","name":"开始"},
                          {"x":0,"y":100,"id":"review","type":"approval","name":"审批","userIds":["102"]},
                          {"x":0,"y":200,"id":"create","type":"action","name":"生成报销单","action":"createExpense"},
                          {"x":0,"y":300,"id":"end","type":"end","name":"结束"}],
                 "edges":[{"id":"first","source":"start","target":"review"},{"id":"next","source":"review","target":"create"},{"id":"last","source":"create","target":"end"}]}
                """;
        String model = expenseModel();
        assertThrows(BizException.class, () -> publish(legacy));
        publish(model);
        // 仿真升级前已发布的执行图，不允许新发布的模型绕开参数校验。
        assertEquals(1, database.jdbc.update("UPDATE t_workflow_release SET model=? WHERE business_type=?", legacy, business));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var task = tasks(id).getFirst();
        actor.set(102L);
        database.transaction.executeWithoutResult(status -> commands.complete(approval(task.getId(), task.getVersion())));
        when(provider.executeReleasedService(document, id, "createExpense", 102L)).thenReturn("", "EX-001");
        assertThrows(BizException.class, () -> advance(id));
        var pending = instances.selectById(id);
        assertEquals("APPROVED", pending.getPending());
        suspendAndResume(pending, "缺少业务回执");
        var finished = advance(id);
        assertEquals("APPROVED", finished.getOutcome());
        assertEquals("EX-001", finished.getReceipt());
        verify(provider, never()).executeService(any(), any(), any());
        var order = inOrder(provider);
        order.verify(provider).completed(document, id, WorkflowBusiness.Outcome.APPROVED);
        order.verify(provider).executeReleasedService(document, id, "createExpense", 102L);
        order.verify(provider).completed(document, id, WorkflowBusiness.Outcome.APPROVED);
        order.verify(provider).executeReleasedService(document, id, "createExpense", 102L);
    }

    @Test
    void votesAreAtomicAndRetryDoesNotDuplicate() {
        var input = request();
        assertThrows(IllegalStateException.class, () -> submissions.submit(input));
        assertThrows(BizException.class, () -> database.transaction.execute(status -> submissions.submit(input)));
        publish(FlowRulesTests.MODEL);
        Long id = database.transaction.execute(status -> submissions.submit(input));
        assertEquals(id, database.transaction.execute(status -> submissions.submit(input)));
        assertThrows(BizException.class, () -> database.transaction.execute(status -> submissions.submit(request())));
        var stage = advance(id);
        var seats = tasks(id);
        assertEquals(3, seats.size());
        assertEquals("同意（自动审批）", seats.getFirst().getOpinion());
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> commands.withdraw(withdrawal(id, stage.getVersion()))));
        actor.set(102L);
        var decision = approval(seats.get(1).getId(), seats.get(1).getVersion());
        database.transaction.executeWithoutResult(status -> commands.complete(decision));
        database.transaction.executeWithoutResult(status -> commands.complete(decision));
        var changed = new TaskCompleteForm(decision.id(), decision.version(), decision.requestId(), true, "已修改的意见");
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> commands.complete(changed)));
        assertEquals("CANCELLED", tasks(id).getLast().getStatus());
        assertEquals("APPROVED", advance(id).getOutcome());
        verify(provider).completed(document, id, WorkflowBusiness.Outcome.APPROVED);
        assertEquals(1, submissions.listBusinessRounds(business, document).size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"FIRST", "ANY", "ALL", "RATIO"})
    void oneNegativeVoteRespectsMultiPersonPolicy(String mode) {
        publish(FlowRulesTests.MODEL.replace("RATIO", mode));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        advance(id);
        var seats = tasks(id);
        boolean countedApplicant = mode.equals("ALL") || mode.equals("RATIO");
        assertEquals(countedApplicant ? 3 : 2, seats.size());
        if (countedApplicant) {
            assertEquals("同意（自动审批）", seats.getFirst().getOpinion());
        }
        var voter = seats.get(seats.size() - 2);
        actor.set(102L);
        assertEquals(actor.get(), voter.getAssigneeId());
        var reject = new TaskCompleteForm(voter.getId(), voter.getVersion(), UUID.randomUUID().toString(), false, "需要补充资料");
        database.transaction.executeWithoutResult(status -> commands.complete(reject));
        if (mode.equals("FIRST") || mode.equals("ALL")) {
            assertEquals("REJECTED", advance(id).getOutcome());
            assertEquals("CANCELLED", tasks(id).getLast().getStatus());
        } else {
            assertEquals("TODO", tasks(id).getLast().getStatus());
            actor.set(103L);
            var agree = approval(seats.getLast().getId(), seats.getLast().getVersion());
            database.transaction.executeWithoutResult(status -> commands.complete(agree));
            assertEquals("APPROVED", advance(id).getOutcome());
        }
    }

    @Test
    void noQualifiedMemberLeavesAnAssignableSeat() {
        String model = FlowRulesTests.MODEL
                .replace("\"userIds\":[\"101\",\"102\",\"103\"]", "\"participantVariable\":\"person\"")
                .replace("\"nodes\":", "\"variables\":[{\"key\":\"person\",\"type\":\"TEXT\",\"defaultValue\":\"9999999999999999999\"}],\"nodes\":");
        publish(model);
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        assertEquals("SUSPENDED", advance(id).getStatus());
        var seat = tasks(id).getFirst();
        var change = new TaskReassignForm(seat.getId(), seat.getVersion(), 102L, "核实部门审批人");
        database.transaction.executeWithoutResult(status -> commands.reassign(change));
        var resume = new InterventionForm(id, instances.selectById(id).getVersion(), "已修正");
        database.transaction.executeWithoutResult(status -> commands.manage(resume, "resume"));
        var assigned = tasks(id).getFirst();
        assertEquals(102L, assigned.getAssigneeId());
        actor.set(102L);
        database.transaction.executeWithoutResult(status -> commands.complete(approval(assigned.getId(), assigned.getVersion())));
        assertEquals("APPROVED", advance(id).getOutcome());
    }

    @Test
    void revokedApplicantCannotStartNewRoundFromOldDraft() {
        publish(FlowRulesTests.MODEL);
        when(members.resolveMembers(11L, java.util.Set.of(101L), java.util.Set.of(), false)).thenReturn(List.of());
        assertThrows(BizException.class, () -> database.transaction.execute(status -> submissions.submit(request())));
        assertTrue(submissions.listBusinessRounds(business, document).isEmpty());
    }

    @Test
    void bindingHistoryRetainsPreviousRevisionsAndFiltersBothSidesOfOrganizationTransfers() throws Exception {
        publish(FlowRulesTests.MODEL);
        var query = new FlowPageForm();
        query.setBusinessType(business);
        var original = directoryService.bindings(query).getRecords().getFirst();
        Long instanceId = database.transaction.execute(status -> submissions.submit(request()));
        var history = new BindingHistoryForm();
        history.setBindingId(original.getId());
        history.setPageSize(1);
        var firstPage = directoryService.bindingHistory(history);
        assertEquals(2L, firstPage.getTotal());
        assertEquals(1, firstPage.getRecords().size());
        var activation = firstPage.getRecords().getFirst();
        assertEquals("ENABLE", activation.getOperation());
        assertEquals(original.getVersion(), activation.getRevision());
        assertFalse(activation.getBefore().getEnabled());
        assertTrue(activation.getAfter().getEnabled());
        history.setPageNum(2);
        var creation = directoryService.bindingHistory(history).getRecords().getFirst();
        assertEquals("CREATE", creation.getOperation());
        assertEquals(null, creation.getBefore());
        assertEquals(activation.getBefore(), creation.getAfter());
        history.setPageNum(1);
        history.setPageSize(10);

        var disable = new BindingEnableForm(original.getId(), original.getVersion(), false);
        database.transaction.executeWithoutResult(status -> {
            directoryService.enable(disable);
            status.setRollbackOnly();
        });
        assertTrue(directoryService.binding(original.getId()).getEnabled());
        assertEquals(2L, directoryService.bindingHistory(history).getTotal());
        database.verifyContention(() -> directoryService.enable(disable), () -> assertThrows(BizException.class, () -> directoryService.enable(disable)));
        var disabled = directoryService.binding(original.getId());
        var hit = runtime.detail(instanceId);
        assertEquals(original.getId(), hit.getBindingId());
        assertEquals(activation.getRevision(), hit.getBindingRevision());
        assertEquals(null, runtime.personalDetail(instanceId).getBindingRevision());
        var design = directoryService.detail(original.getDefinitionId());
        actor.set(102L);
        var nextRelease = database.transaction.execute(status -> designs.publish(new PublishForm(design.getId(), design.getVersion())));
        var edit = new BindingForm();
        edit.setId(disabled.getId());
        edit.setVersion(disabled.getVersion());
        edit.setName("总部本级");
        edit.setPriority(110);
        edit.setOrgId(11L);
        edit.setDefinitionId(nextRelease.getDefinitionId());
        edit.setReleaseId(nextRelease.getId());
        edit.setCondition("""
                {"field":"days","operator":"GT","value":3.000000000000000001}
                """);
        var local = database.transaction.execute(status -> directoryService.saveBinding(edit));
        var changes = directoryService.bindingHistory(history);
        assertEquals(4L, changes.getTotal());
        assertEquals("DISABLE", changes.getRecords().get(1).getOperation());
        var updated = changes.getRecords().getFirst();
        assertEquals("EDIT", updated.getOperation());
        assertEquals(102L, updated.getActorId());
        assertEquals("用户102", updated.getActorName());
        assertTrue(updated.getChangeTime() != null);
        assertEquals(original.getName(), updated.getBefore().getName());
        assertEquals(original.getPriority(), updated.getBefore().getPriority());
        assertEquals(1, updated.getBefore().getPublishedVersion());
        assertEquals(null, updated.getBefore().getOrgId());
        assertEquals(local.getVersion(), updated.getRevision());
        assertEquals(nextRelease.getId(), updated.getAfter().getReleaseId());
        assertEquals(2, updated.getAfter().getPublishedVersion());
        assertEquals(11L, updated.getAfter().getOrgId());
        assertEquals("总部", updated.getAfter().getOrgName());
        assertEquals(110, updated.getAfter().getPriority());
        assertEquals("3.000000000000000001", FlowRules.read(updated.getAfter().getCondition()).path("value").textValue());

        // 上一版适用于全部组织，普通用户只能看到调入本组织后的快照。
        when(current.isAdministrator()).thenReturn(false);
        when(current.getOrgId()).thenReturn(11L);
        var visible = directoryService.bindingHistory(history);
        assertEquals(1L, visible.getTotal());
        assertEquals(null, visible.getRecords().getFirst().getBefore());
        assertEquals(updated.getAfter(), visible.getRecords().getFirst().getAfter());
        when(current.getOrgId()).thenReturn(12L);
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> directoryService.bindingHistory(history)).getCode());
        when(current.isAdministrator()).thenReturn(true);
        edit.setIncludeChildren(true);
        edit.setVersion(local.getVersion());
        edit.setCondition("  \t");
        var cleared = database.transaction.execute(status -> directoryService.saveBinding(edit));
        assertEquals(null, cleared.getCondition());
        assertEquals(null, database.jdbc.queryForObject("SELECT condition FROM t_workflow_binding WHERE id = ?", String.class, original.getId()));
        assertEquals(null, directoryService.bindingHistory(history).getRecords().getFirst().getAfter().getCondition());
        when(current.getOrgId()).thenReturn(11L);
        when(current.isAdministrator()).thenReturn(false);
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> directoryService.bindingHistory(history)).getCode());
    }

    @Test
    void formerMemberCannotWithdrawByInstanceId() {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        var stage = advance(id);
        when(members.resolveMembers(11L, java.util.Set.of(101L), java.util.Set.of(), false)).thenReturn(List.of());
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> commands.withdraw(withdrawal(id, stage.getVersion()))));
        assertEquals("RUNNING", instances.selectById(id).getStatus());
    }

    @Test
    void losingMembershipWhileWaitingForInstanceLockRollsBackWithdrawalReceipt() {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        var request = withdrawal(id, advance(id).getVersion());
        var employed = new AtomicBoolean(true);
        when(members.resolveMembers(11L, java.util.Set.of(101L), java.util.Set.of(), false)).thenAnswer(call -> employed.get() ? List.of(101L) : List.of());
        // 等待关系成立后才调离。让异常退出整个撤回事务，验证失败请求不占用回执。
        var failure = assertThrows(ExecutionException.class,
                () -> database.verifyContention(() -> writer.lock(id), () -> commands.withdraw(request), () -> employed.set(false)));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertInstanceOf(BizException.class, failure.getCause()).getCode());
        assertEquals("RUNNING", instances.selectById(id).getStatus());
        verify(provider, never()).completed(document, id, WorkflowBusiness.Outcome.WITHDRAWN);
        employed.set(true);
        database.transaction.executeWithoutResult(status -> commands.withdraw(request));
        assertEquals("WITHDRAWN", instances.selectById(id).getOutcome());
    }

    @Test
    void simultaneousWithdrawalRetryUsesReceiptBeforeRelockingSource() throws Exception {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        var request = withdrawal(id, advance(id).getVersion());
        database.verifyContention(() -> commands.withdraw(request), () -> commands.withdraw(request));
        verify(provider).lock(document, id);
        verify(provider).completed(document, id, WorkflowBusiness.Outcome.WITHDRAWN);
    }

    @Test
    void withdrawalWinsLockAndMakesFirstVoteStale() throws Exception {
        publish(FlowRulesTests.MODEL.replace("RATIO", "FIRST"));
        Long id = database.transaction.execute(status -> submissions.submit(request()));
        var stage = advance(id);
        var seats = tasks(id);
        assertEquals(2, seats.size());
        var task = seats.getFirst();
        database.verifyContention(() -> commands.withdraw(withdrawal(id, stage.getVersion())), () -> {
            actor.set(task.getAssigneeId());
            assertThrows(BizException.class, () -> commands.complete(approval(task.getId(), task.getVersion())));
        });
        assertEquals("WITHDRAWN", instances.selectById(id).getOutcome());
        assertTrue(tasks(id).stream().allMatch(item -> item.getStatus().equals("CANCELLED")));
        var next = database.transaction.execute(status -> submissions.submit(request()));
        assertEquals(2, instances.selectById(next).getRound());
    }
}
