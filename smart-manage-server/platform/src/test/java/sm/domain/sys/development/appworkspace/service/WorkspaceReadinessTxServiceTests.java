package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.role.model.vo.UserEffectivePermissionVO;
import sm.domain.sys.base.role.service.AuthorizationQueryService;
import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceAppVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Choice;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billdesign.service.BillReadinessService.ObjectInfo;
import sm.domain.sys.development.billdesign.service.BillReadinessService.Reference;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowReadiness.Automatic;
import sm.system.workflow.WorkflowReadiness.Coverage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkspaceReadinessTxServiceTests {
    private static final String APP = "demo.office";
    private static final String KEY = APP + ".request";
    private final BillReadinessService bills = mock(BillReadinessService.class);
    private final WorkspaceAccess access = mock(WorkspaceAccess.class);
    private final AuthorizationQueryService authorization = mock(AuthorizationQueryService.class);
    private final WorkspaceNavigation navigation = mock(WorkspaceNavigation.class);
    private final UserDataScopeReader scopes = mock(UserDataScopeReader.class);
    private WorkspaceReadinessTxService service;

    @BeforeEach
    void setUp() {
        var directory = mock(WorkspaceDirectory.class);
        when(directory.catalog()).thenReturn(List.of(new WorkspaceAppVO("demo", "演示", "office", "办公", 1L, 2L, true, true, true, 1)));
        menus(List.of(menu("request", null, 1L, true)));
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Choice>>any(), eq(APP + "."))).thenReturn(List.of(new Choice(KEY, "申请", "1")));
        when(bills.inspect(KEY)).thenReturn(info(false));
        service = new WorkspaceReadinessTxService(directory, navigation, access, bills, authorization, scopes, jdbc, mock(WorkspaceReportReadiness.class),
                mock(WorkspaceConversionReadiness.class), mock(WorkspaceOutputReadiness.class));
    }

    private static WorkspaceMenuForm menu(String number, String parent, long permission, boolean enabled) {
        var menu = new MenuSaveForm();
        menu.setLevel("group".equals(number) ? MenuLevelEnum.CATEGORY : MenuLevelEnum.PAGE);
        menu.setComponent("group".equals(number) ? null : "demo/office/request");
        menu.setName(number);
        menu.setNumber(number);
        menu.setPermissionId(permission);
        return new WorkspaceMenuForm(menu, parent, enabled);
    }

    private void menus(List<WorkspaceMenuForm> entries) {
        when(navigation.read(APP, false)).thenReturn(new WorkspaceNavigation.State(1L, "1", entries, null));
    }

    @Test
    void clientBindingsCarryTheInspectedPublicationVersion() {
        var binding = new BillReadinessService.Client("fill", "fill.v1", "form.open");
        when(bills.inspect(KEY)).thenReturn(new ObjectInfo(KEY, "申请", 7, false, List.of("save"), null, false, true, null, true,
                false, List.of(), false, List.of(binding)));
        var result = service.inspect(new WorkspaceReadinessForm(APP, KEY, Scenario.CONFIG, null, null));
        assertThat(result.clients()).singleElement().satisfies(item -> {
            assertThat(item.source()).isEqualTo(KEY);
            assertThat(item.version()).isEqualTo(7);
            assertThat(item.id()).isEqualTo(binding.id());
            assertThat(item.event()).isEqualTo(binding.event());
            assertThat(item.key()).isEqualTo(binding.key());
        });
    }

    @Test
    void anyEnabledAndAuthorizedMenuPathIsEnough() {
        var inactive = menu("request", null, 1L, false);
        var denied = menu("restricted", null, 88L, true);
        var alias = menu("alias", "group", 1L, true);
        menus(List.of(inactive, denied, alias, menu("group", null, 2L, true)));
        assertThat(inspect(Scenario.READ, "listPage", "detail")).noneMatch(item -> "BLOCK".equals(item.status()));
        menus(List.of(inactive, alias, menu("group", null, 88L, true)));
        assertThat(inspect(Scenario.READ, "listPage", "detail")).anyMatch(item -> item.check().equals("菜单授权") && item.reason().contains("group"));
        menus(List.of(inactive, alias, menu("group", null, 2L, false)));
        assertThat(inspect(Scenario.READ, "listPage", "detail")).anyMatch(item -> item.check().equals("菜单入口") && item.status().equals("BLOCK"));
    }

    @Test
    void deleteDoesNotRequireDetailOrReferencePermission() {
        var checks = inspect(Scenario.DELETE, "listPage", "delete");
        assertThat(checks).noneMatch(item -> "BLOCK".equals(item.status()) || "资料引用".equals(item.check()));
        assertThat(checks).anyMatch(item -> "功能权限".equals(item.check()) && "PASS".equals(item.status()));
    }

    @Test
    void readinessResolvesRoleActionsUsingTheRegisteredKeys() {
        var policy = new BillDataPolicy(null, List.of("read", "save", "submit", "delete"));
        when(bills.inspect(KEY)).thenReturn(new ObjectInfo(KEY, "申请", 1, false, List.of("save", "submit", "delete"), policy,
                false, true, null, true, false, List.of(), false));
        var local = new DataScope(false, false, Set.of(3L), 9L);
        when(scopes.resolveFor(9L, 3L, KEY, "READ")).thenReturn(local);
        when(scopes.resolveFor(9L, 3L, KEY, "SAVE")).thenReturn(local);
        when(scopes.resolveFor(9L, 3L, KEY, "SUBMIT")).thenReturn(local);
        when(scopes.resolveFor(9L, 3L, KEY, "DELETE")).thenReturn(new DataScope(false, false, Set.of(), 9L));
        assertThat(inspect(Scenario.SUBMIT, "listPage", "detail", "save", "submit")).noneMatch(item -> "BLOCK".equals(item.status()));
        assertThat(inspect(Scenario.DELETE, "listPage", "delete")).anyMatch(item -> "BLOCK".equals(item.status()) && "删除范围".equals(item.check()));
    }

    @Test
    void missingReferenceOnlyBlocksWritesThatUnconditionallyNeedIt() {
        assertThat(inspect(Scenario.READ, "listPage", "detail")).anyMatch(item -> "REVIEW".equals(item.status()) && item.reason().contains("不回显"));
        assertThat(inspect(Scenario.CREATE, "listPage", "detail", "save")).noneMatch(item -> "BLOCK".equals(item.status()));
        assertThat(inspect(Scenario.SUBMIT, "listPage", "detail", "save", "submit"))
                .anyMatch(item -> "BLOCK".equals(item.status()) && item.reason().contains("必填引用"));
    }

    private void allowFlowInspection(boolean approvals) {
        var flows = mock(WorkspaceFlows.class);
        when(access.allowed("FLOW", true)).thenReturn(true);
        when(access.allowed("RULE", true)).thenReturn(true);
        when(access.flows()).thenReturn(flows);
        when(flows.canInspectApprovals()).thenReturn(approvals);
    }

    @Test
    void designInspectionDoesNotGrantAccessToApprovalDetails() {
        allowFlowInspection(false);
        when(bills.inspect(KEY)).thenReturn(info(true));
        var result = service.inspect(new WorkspaceReadinessForm(APP, KEY, Scenario.CONFIG, null, null));
        assertThat(result.items()).filteredOn(item -> item.check().equals("审批方案")).singleElement().satisfies(item -> {
            assertThat(item.status()).isEqualTo("REVIEW");
            assertThat(item.reason()).contains("流程管理", "无法排除审批阻断");
        });
        verify(bills, never()).routing(KEY, 1, null);
    }

    @Test
    void checksPermissionsAgainstACompletePushPathRatherThanTheUnionOfTargets() {
        var first = APP + ".expense";
        var second = APP + ".order";
        allowFlowInspection(true);
        when(bills.inspect(KEY)).thenReturn(new ObjectInfo(KEY, "申请", 1, false, List.of("save", "submit"), null,
                false, true, null, true, true, List.of(), false));
        for (var key : List.of(first, second)) {
            when(bills.inspect(key)).thenReturn(new ObjectInfo(key, "目标", 1, false, List.of("save"), null,
                    false, true, null, true, false, List.of(), false));
        }
        var targets = List.of(first, second);
        var nodes = targets.stream().map(key -> new Automatic("常规", "自动生成", "执行转换", "push", "2", key)).toList();
        var either = new Coverage(2, true, nodes, List.of(), allowed -> !allowed.isEmpty());
        var both = new Coverage(1, false, nodes, List.of(), allowed -> allowed.containsAll(targets));
        when(bills.routing(KEY, 1, 3L)).thenReturn(either, both, either);
        String[] grants = {"listPage", "detail", "save", "submit", "demo:office:expense:listPage", "demo:office:expense:detail", "demo:office:expense:save"};
        assertThat(inspect(Scenario.PUSH, grants))
                .noneMatch(item -> "BLOCK".equals(item.status()))
                .anyMatch(item -> second.equals(item.code()) && item.reason().contains("若执行该目标将失败"))
                .anyMatch(item -> item.check().equals("自动节点") && item.reason().contains("自动生成") && item.reason().contains("版本 2"));
        assertThat(inspect(Scenario.PUSH, grants)).anyMatch(item -> second.equals(item.code()) && "BLOCK".equals(item.status()));
        assertThat(inspect(Scenario.PUSH, "listPage", "detail", "save", "submit"))
                .filteredOn(item -> "BLOCK".equals(item.status())).extracting(Item::code).containsExactly(first, second);
    }

    @Test
    void automaticPushExplainsInteractiveReferencesAndDistinguishesMandatoryFromConditionalWrites() {
        allowFlowInspection(true);
        var expense = APP + ".expense";
        var order = APP + ".order";
        var source = new Reference(APP + ".leave", "请假申请", false, true, true, true);
        var project = new Reference(APP + ".project", "费用项目", true, true, true, true);
        var equipment = new Reference(APP + ".equipment", "设备", true, true, false, true);
        when(bills.inspect(KEY)).thenReturn(new ObjectInfo(KEY, "申请", 1, false, List.of("save", "submit"), null,
                false, true, null, true, true, List.of(source), false));
        when(bills.inspect(expense)).thenReturn(new ObjectInfo(expense, "报销", 1, false, List.of("save"), null,
                false, true, null, true, false, List.of(project), false));
        when(bills.inspect(order)).thenReturn(new ObjectInfo(order, "订单", 1, false, List.of("save"), null,
                false, true, null, true, false, List.of(equipment), false));
        var nodes = List.of(expense, order).stream().map(key -> new Automatic("常规", "自动生成", "执行转换", "push", "2", key)).toList();
        var both = new Coverage(1, false, nodes, List.of(), allowed -> allowed.containsAll(List.of(expense, order)));
        var either = new Coverage(2, true, nodes, List.of(), allowed -> !allowed.isEmpty());
        var ordinary = new Coverage(1, false, List.of(), List.of(), allowed -> false);
        when(bills.routing(KEY, 1, 3L)).thenReturn(both, either, both, ordinary);
        String[] grants = {"listPage", "detail", "save", "submit", "demo:office:expense:listPage", "demo:office:expense:detail", "demo:office:expense:save",
                "demo:office:order:listPage", "demo:office:order:detail", "demo:office:order:save"};

        assertThat(inspect(Scenario.PUSH, grants)).filteredOn(item -> item.check().equals("自动节点引用"))
                .allMatch(item -> item.reason().contains("交互登录身份"))
                .anyMatch(item -> KEY.equals(item.code()) && item.reason().contains("请假申请") && "REVIEW".equals(item.status()))
                .anyMatch(item -> expense.equals(item.code()) && item.reason().contains(project.key()) && "BLOCK".equals(item.status()))
                .anyMatch(item -> order.equals(item.code()) && item.reason().contains("设备") && "REVIEW".equals(item.status()));
        assertThat(inspect(Scenario.PUSH, grants)).noneMatch(item -> "BLOCK".equals(item.status()))
                .anyMatch(item -> expense.equals(item.code()) && item.reason().contains("若执行该目标将失败"));
        assertThat(inspect(Scenario.SUBMIT, grants)).noneMatch(item -> "BLOCK".equals(item.status()))
                .anyMatch(item -> expense.equals(item.code()) && item.reason().contains("交互登录身份"));
        assertThat(inspect(Scenario.SUBMIT, grants)).noneMatch(item -> item.check().equals("自动节点引用"));
        assertThat(inspect(Scenario.CREATE, grants)).noneMatch(item -> item.check().equals("自动节点引用"));
    }

    @Test
    void missingWorkflowIsBlockingEvenIfTheOperatorCannotBrowseFlows() {
        when(bills.inspect(KEY)).thenReturn(info(true));
        doThrow(new BizException(ResultEnum.PARAM_ERROR, "未装配工作流")).when(bills).requireWorkflow();
        var result = service.inspect(new WorkspaceReadinessForm(APP, KEY, Scenario.CONFIG, null, null));
        assertThat(result.items()).anyMatch(item -> "BLOCK".equals(item.status()) && item.reason().contains("未装配工作流"));
        verifyNoInteractions(access);
    }

    @Test
    void optionalCommandNeverBlocksOrdinaryEditButItsOwnTaskRequiresFieldsAndIndependentGrant() {
        var command = new BillReadinessService.CommandCheck("command_fix", false,
                List.of(new BillReadinessService.ServiceStep("round", "round.v2", "items", false)));
        when(bills.command(KEY, "fix", 3L, 9L)).thenReturn(command);
        var ordinary = inspect(Scenario.EDIT, "listPage", "detail", "save");
        assertThat(ordinary).noneMatch(item -> "BLOCK".equals(item.status()));
        var result = service.inspect(new WorkspaceReadinessForm(APP, KEY, Scenario.COMMAND, 9L, 3L, "fix"));
        assertThat(result.items()).anyMatch(item -> "命令授权".equals(item.check()) && item.reason().contains("command_fix") && "BLOCK".equals(item.status()))
                .anyMatch(item -> "参数权限".equals(item.check()) && "FIELD".equals(item.location()))
                .anyMatch(item -> "操作服务".equals(item.check()) && item.path().endsWith("round / items") && item.reason().contains("round.v2"));
    }

    private List<Item> inspect(Scenario scenario, String... grants) {
        var person = new UserEffectivePermissionVO();
        person.setAdministrator(false);
        person.setEnabled(true);
        person.setOrgId(3L);
        person.setName("复核");
        var assignment = new UserEffectivePermissionVO.Assignment();
        assignment.setOrgId(3L);
        assignment.setEnabled(true);
        assignment.setArchived(false);
        assignment.setOrgName("总部");
        person.setAssignments(List.of(assignment));
        var permissions = new ArrayList<UserEffectivePermissionVO.Permission>();
        for (String grant : grants) {
            var permission = new UserEffectivePermissionVO.Permission();
            permission.setId(1L + permissions.size());
            permission.setNumber(grant.contains(":") ? grant : "demo:office:request:" + grant);
            permission.setRoleNames("复核员");
            permissions.add(permission);
        }
        person.setPermissions(permissions);
        when(authorization.effectivePermissions(any())).thenReturn(person);
        return service.inspect(new WorkspaceReadinessForm(APP, KEY, scenario, 9L, 3L)).items();
    }

    private ObjectInfo info(boolean workflow) {
        var reference = new Reference(APP + ".project", "项目", true, false, false, true);
        return new ObjectInfo(KEY, "申请", 1, false, List.of("save", "submit", "delete"), null, false, true, null, true, workflow,
                List.of(reference), false);
    }
}
