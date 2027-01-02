package sm.domain.sys.development.appworkspace.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.converter.WorkspaceGroupConverter;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupDeleteForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMoveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspacePageForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceAppVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceGroupVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;
import sm.system.exception.BizException;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class WorkspaceGroupPostgresTests {
    private static final String APP = "verifyspace.travel";
    private static final String OTHER = "verifyspace.cost";
    private final PostgresWriteFixture database = new PostgresWriteFixture(WorkspaceGroupMapper.class);
    private final WorkspaceAccess access = mock(WorkspaceAccess.class);
    private final BillObjectCatalogService objects = mock(BillObjectCatalogService.class);
    private WorkspaceResources resources;
    private WorkspaceDirectory directory;
    private WorkspaceGroupService service;
    private WorkspaceGroupingService grouping;

    @BeforeEach
    void prepare() throws Exception {
        var session = database.session();
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenReturn(1L);
        GlobalConfigUtils.getGlobalConfig(session.getConfiguration()).setMetaObjectHandler(new BaseEntityAuditMetaObjectHandler(operator));
        var mapper = session.getMapper(WorkspaceGroupMapper.class);
        var user = mock(CurrentUserContext.class);
        when(user.getUserId()).thenReturn(1L);
        directory = new WorkspaceDirectory(database.jdbc, mapper);
        when(access.allowed("DESIGN", false)).thenReturn(true);
        when(access.allowed("CODE", false)).thenReturn(true);
        resources = new WorkspaceResources(access, directory, new WorkspaceProjection(database.jdbc, access, objects));
        var tx = new WorkspaceGroupTxService(directory, mapper, resources, user);
        service = new WorkspaceGroupService(directory, mapper, Mappers.getMapper(WorkspaceGroupConverter.class), tx);
        grouping = new WorkspaceGroupingService(directory, mapper, database.jdbc, user);
    }

    @Test
    void migrationRegistersASeparateAdministratorFeatureWithAllCommands() {
        var permissions = database.jdbc.queryForList("""
                SELECT permission.number FROM t_sys_permission permission
                JOIN t_sys_feature feature ON feature.id=permission.feature_id
                WHERE feature.feature_key='sys/development/app-workspace' AND permission.administrator_only
                """, String.class);
        assertEquals(Set.of(WorkspacePermission.LIST_PAGE, WorkspacePermission.CATALOG, WorkspacePermission.GROUPS,
                WorkspacePermission.SAVE_GROUP, WorkspacePermission.DELETE_GROUP, WorkspacePermission.MOVE, WorkspacePermission.RELATIONS,
                WorkspacePermission.CREATE_APP, WorkspacePermission.CHANGE_STATUS, WorkspacePermission.MENUS, WorkspacePermission.SAVE_MENUS,
                WorkspacePermission.APPLY_MENUS, WorkspacePermission.READINESS, WorkspacePermission.INITIALIZE, WorkspacePermission.FORMULA_CATALOG, WorkspacePermission.FORMULAS,
                WorkspacePermission.SAVE_FORMULA, WorkspacePermission.PUBLISH_FORMULA, WorkspacePermission.SIMULATE_FORMULA,
                WorkspacePermission.REPORT_CATALOG, WorkspacePermission.REPORT, WorkspacePermission.SAVE_REPORT, WorkspacePermission.PUBLISH_REPORT, WorkspacePermission.HOME_LAYOUT, WorkspacePermission.SAVE_HOME_LAYOUT, WorkspacePermission.PUBLISH_HOME_LAYOUT,
                WorkspacePermission.PRINT_TEMPLATES, WorkspacePermission.SAVE_PRINT_TEMPLATE, WorkspacePermission.PUBLISH_PRINT_TEMPLATE,
                WorkspacePermission.RELEASE_PLAN, WorkspacePermission.SAVE_RELEASE_PLAN, WorkspacePermission.EXECUTE_RELEASE),
                Set.copyOf(permissions));
        assertEquals(WorkspacePermission.LIST_PAGE, database.jdbc.queryForObject("""
                SELECT permission.number FROM t_sys_menu menu JOIN t_sys_permission permission ON permission.id=menu.permission_id
                JOIN t_sys_feature feature ON feature.id=menu.feature_id AND feature.id=permission.feature_id
                JOIN t_sys_app app ON app.id=menu.app_id AND app.id=feature.app_id
                WHERE menu.number='app_workspace' AND app.number='development' AND menu.component=feature.feature_key
                     AND menu.path='/sys/development/app-workspace' AND menu.parent_id=0
                """, String.class));
    }

    @Test
    void listsEmptyEnabledApplicationsAndChecksBothLevelsBeforeWriting() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            applications();
            database.jdbc.update("UPDATE t_sys_app SET enabled=false WHERE id=-9462302");
            database.jdbc.update("INSERT INTO t_sys_app(id,domain_id,number,name,icon) VALUES (-9462303,-9462300,'Verify-Bad','编码不规范','app')");
            assertEquals(List.of(new WorkspaceAppVO("verifyspace", "设计领域", "travel", "差旅应用", -9462301L, -9462300L, false, true, false, 0)),
                    service.catalog().stream().filter(item -> "verifyspace".equals(item.domain())).toList());
            assertTrue(service.groups(APP).isEmpty());
            assertThrows(BizException.class, () -> directory.require("verifyspace.Verify-Bad"));
            assertThrows(BizException.class, () -> create(OTHER, "disabled", null));
            database.jdbc.update("UPDATE t_sys_domain SET enabled=false WHERE id=-9462300");
            assertThrows(BizException.class, () -> create(APP, "disabled", null));
            assertTrue(service.catalog().stream().noneMatch(item -> "verifyspace".equals(item.domain())));
        });
    }

    @Test
    void checksParentChainVersionAndApplicationBeforeChangingGroups() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            applications();
            var root = create(APP, "申请", null);
            var child = create(APP, "费用", root.id());
            var other = create(OTHER, "申请", null);
            assertThrows(BizException.class, () -> create(OTHER, "费用", root.id()));
            assertThrows(BizException.class, () -> reparent(APP, child, other.id()));
            assertThrows(BizException.class, () -> reparent(APP, root, child.id()));
            assertThrows(BizException.class, () -> reparent(APP, root, root.id()));
            assertThrows(BizException.class, () -> reparent(OTHER, child, null));
            assertThrows(BizException.class, () -> delete(OTHER, child));
            assertThrows(BizException.class, () -> delete(APP, root));
            var changed = reparent(APP, child, null);
            assertEquals(1, changed.version());
            assertThrows(BizException.class, () -> delete(APP, child));
            assertThrows(BizException.class, () -> reparent(APP, child, root.id()));
            delete(APP, root);
            assertEquals(List.of(changed), service.groups(APP));
            assertEquals(List.of(other), service.groups(OTHER));
            assertEquals(ResultEnum.UNIQUE_CONFLICT.getCode(),
                    assertThrows(BizException.class, () -> create(APP, changed.number(), null)).getCode());
        });
    }

    @Test
    void joinsResourceTransactionAndGuardsStaleMovesAndNonemptyGroups() {
        assertThrows(IllegalStateException.class, () -> grouping.assign(APP, "BILL", "11", 1L));
        assertThrows(IllegalStateException.class, () -> grouping.remove("BILL", "11"));
        try (var permissions = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                applications();
                var first = create(APP, "apply", null);
                var second = create(APP, "expense", null);
                var other = create(OTHER, "apply", null);
                database.jdbc.update("""
                        INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                        VALUES (11,'verifyspace.travel.request','出差申请','{}',1,1)
                        """);
                database.jdbc.update("""
                        INSERT INTO t_sys_bill_conversion(id,number,name,source_key,target_key,source_version,target_version,draft,create_user,update_user)
                        VALUES (11,'verifyCreateExpense','生成报销单','verifyspace.travel.request','verifyspace.cost.expense',1,1,'{}',1,1)
                        """);
                long appId = directory.require(APP);
                grouping.assign(APP, "BILL", "11", first.id());
                permissions.verify(() -> StpUtil.checkPermissionAnd(WorkspacePermission.LIST_PAGE, WorkspacePermission.MOVE));
                assertThrows(BizException.class, () -> grouping.assign(OTHER, "BILL", "12", first.id()));
                assertThrows(BizException.class, () -> delete(APP, first));
                assertThrows(BizException.class, () -> service.move(new WorkspaceMoveForm(APP, "BILL", "11", first.id(), other.id())));
                assertEquals(Map.of("11", first.id()), directory.memberships(appId, "BILL"));
                service.move(new WorkspaceMoveForm(APP, "BILL", "11", first.id(), second.id()));
                assertThrows(BizException.class, () -> service.move(new WorkspaceMoveForm(APP, "BILL", "11", first.id(), null)));
                assertEquals(Map.of("11", second.id()), directory.memberships(appId, "BILL"));
                service.move(new WorkspaceMoveForm(APP, "BILL", "11", second.id(), null));
                assertTrue(directory.memberships(appId, "BILL").isEmpty());
                service.move(new WorkspaceMoveForm(APP, "RULE", "11", null, first.id()));
                assertEquals(first.id(), resources.find(APP, "RULE", "11").groupId());
                assertThrows(BizException.class, () -> service.move(new WorkspaceMoveForm(OTHER, "RULE", "11", null, other.id())));
                grouping.remove("BILL", "11");
                assertEquals(Map.of("11", first.id()), directory.memberships(appId, "RULE"));
                grouping.remove("RULE", "11");
                delete(APP, first);
            });
        }
    }

    @Test
    void checksExactResourceIdentityAndFiltersBeforePaginatingDesignsAndCodeObjects() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            applications();
            var group = create(APP, "apply", null);
            var other = create(OTHER, "other", null);
            database.jdbc.update("""
                    INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                    VALUES (1,'verifyspace.travel.request','出差申请','{}',1,1),(2,'verifyspace.cost.request','费用申请','{}',1,1)
                    """);
            database.jdbc.update("""
                    INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq)
                    VALUES (-9462391,'verifyspace/travel/leave',-9462301,'请假申请',10)
                    """);
            when(objects.codeDefinitions(APP)).thenReturn(List.of(new BillDescriptor("verifyspace.travel.leave", "请假申请", 1,
                    "CODE", List.of(), List.of(), List.of())));
            var page = new WorkspacePageForm();
            page.setApplication(APP);
            page.setKind("BILL");
            database.jdbc.update("""
                    INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                    VALUES (3,'verifyspace.travel.city','差旅城市','{"schemaVersion":3,"definition":{"masterData":{"structure":"FLAT"}}}',1,1)
                    """);
            page.setObjectKind("MASTER_DATA");
            var masters = resources.page(page);
            assertEquals(1, masters.getTotal());
            assertEquals("MASTER_DATA", masters.getRecords().getFirst().objectKind());
            assertEquals("verifyspace.travel.city", masters.getRecords().getFirst().number());
            page.setObjectKind("BILL");
            assertEquals(2, resources.page(page).getTotal());
            page.setObjectKind(null);
            page.setKeyword("申请");
            page.setPageSize(1);
            page.setPageNum(2);
            assertEquals(2, resources.page(page).getTotal());
            String codeId = "CODE:verifyspace.travel.leave";
            assertEquals(codeId, resources.page(page).getRecords().getFirst().resourceId());
            assertThrows(BizException.class, () -> service.move(new WorkspaceMoveForm(APP, "BILL", "01", null, group.id())));
            assertThrows(BizException.class, () -> service.move(new WorkspaceMoveForm(OTHER, "BILL", "1", null, other.id())));
            assertThrows(BizException.class, () -> service.move(new WorkspaceMoveForm(APP, "BILL", "2", null, group.id())));
            service.move(new WorkspaceMoveForm(APP, "BILL", "1", null, group.id()));
            page.setPageNum(1);
            page.setUngrouped(true);
            assertEquals(1, resources.page(page).getTotal());
            assertEquals(codeId, resources.page(page).getRecords().getFirst().resourceId());
            service.move(new WorkspaceMoveForm(APP, "BILL", codeId, null, group.id()));
            assertEquals(0, resources.page(page).getTotal());
            page.setUngrouped(false);
            page.setGroupId(group.id());
            assertEquals(2, resources.page(page).getTotal());
            when(access.allowed("DESIGN", false)).thenReturn(false);
            assertEquals(1, resources.page(page).getTotal());
            assertEquals(codeId, resources.page(page).getRecords().getFirst().resourceId());
            assertThrows(BizException.class, () -> service.move(new WorkspaceMoveForm(APP, "BILL", "1", group.id(), null)));
            service.move(new WorkspaceMoveForm(APP, "BILL", codeId, group.id(), null));
            assertEquals(0, resources.page(page).getTotal());
        });
    }

    @Test
    void concurrentAssignmentsRejectTheSecondStaleChoiceAndAllowMovingOut() throws Exception {
        applications();
        try {
            database.jdbc.update("""
                    INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                    VALUES (-9462312,'verifyspace.travel.request','出差申请','{}',1,1)
                    """);
            var first = database.transaction.execute(status -> create(APP, "apply", null));
            var second = database.transaction.execute(status -> create(APP, "expense", null));
            database.verifyContention(() -> service.move(new WorkspaceMoveForm(APP, "BILL", "-9462312", null, first.id())),
                    () -> assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class,
                            () -> service.move(new WorkspaceMoveForm(APP, "BILL", "-9462312", null, second.id()))).getCode()));
            assertEquals(Map.of("-9462312", first.id()), directory.memberships(directory.require(APP), "BILL"));
            database.transaction.executeWithoutResult(status -> service.move(new WorkspaceMoveForm(APP, "BILL", "-9462312", first.id(), null)));
            assertTrue(directory.memberships(directory.require(APP), "BILL").isEmpty());
        } finally {
            database.jdbc.update("DELETE FROM t_sys_workspace_member WHERE app_id=-9462301");
            database.jdbc.update("DELETE FROM t_sys_bill_design WHERE id=-9462312");
            clearApplications();
        }
    }

    @Test
    void failingGroupChoiceRollsBackTheCallersWrite() {
        try (var permissions = mockStatic(StpUtil.class)) {
            assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> {
                applications();
                var wrongGroup = create(OTHER, "apply", null);
                database.jdbc.update("""
                        INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                        VALUES (-9462311,'verifyspace.travel.request','出差申请','{}',1,1)
                        """);
                grouping.assign(APP, "BILL", "-9462311", wrongGroup.id());
            }));
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_design WHERE id=-9462311", Integer.class));
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_sys_workspace_group WHERE app_id=-9462302", Integer.class));
        }
    }

    @Test
    void concurrentOppositeMovesSeeTheCommittedParentChain() throws Exception {
        applications();
        try {
            var first = database.transaction.execute(status -> create(APP, "apply", null));
            var second = database.transaction.execute(status -> create(APP, "expense", null));
            database.verifyContention(() -> reparent(APP, first, second.id()),
                    () -> assertThrows(BizException.class, () -> reparent(APP, second, first.id())));
            assertEquals(1, service.groups(APP).stream().filter(group -> group.parentId() == null).count());
        } finally {
            clearApplications();
        }
    }

    private void clearApplications() {
        database.jdbc.update("DELETE FROM t_sys_workspace_group WHERE app_id=-9462301");
        database.jdbc.update("DELETE FROM t_sys_app WHERE domain_id=-9462300");
        database.jdbc.update("DELETE FROM t_sys_domain WHERE id=-9462300");
    }

    private void applications() {
        database.jdbc.update("INSERT INTO t_sys_domain(id,number,name) VALUES (-9462300,'verifyspace','设计领域')");
        database.jdbc.update("""
                INSERT INTO t_sys_app(id,domain_id,number,name,icon)
                VALUES (-9462301,-9462300,'travel','差旅应用','app'),(-9462302,-9462300,'cost','费用应用','app')
                """);
    }

    private WorkspaceGroupVO create(String app, String number, Long parentId) {
        return service.saveGroup(new WorkspaceGroupSaveForm(app, null, null, number, number + "分组", parentId, 10));
    }

    private WorkspaceGroupVO reparent(String app, WorkspaceGroupVO group, Long parentId) {
        return service.saveGroup(new WorkspaceGroupSaveForm(app, group.id(), group.version(), group.number(), group.name(), parentId, group.seq()));
    }

    private void delete(String app, WorkspaceGroupVO group) {
        service.deleteGroup(new WorkspaceGroupDeleteForm(app, group.id(), group.version()));
    }
}
