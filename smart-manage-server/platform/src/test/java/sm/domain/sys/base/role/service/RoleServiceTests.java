package sm.domain.sys.base.role.service;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.datascope.model.DataScopeRuleSnapshot;
import sm.domain.sys.base.datascope.service.DataScopeConfigurationService;
import sm.domain.sys.base.permission.model.vo.PermissionSelectVO;
import sm.domain.sys.base.permission.service.PermissionService;
import sm.domain.sys.base.role.converter.RoleConverterImpl;
import sm.domain.sys.base.role.mapper.RoleDefaultMapper;
import sm.domain.sys.base.role.mapper.RoleMapper;
import sm.domain.sys.base.role.mapper.RolePermissionMapper;
import sm.domain.sys.base.role.model.entity.RoleEntity;
import sm.domain.sys.base.role.model.form.RoleDataScopeAssignForm;
import sm.domain.sys.base.role.model.form.RoleDataScopeRuleForm;
import sm.domain.sys.base.role.model.form.RoleSelectForm;
import sm.domain.sys.base.role.model.vo.RoleMenuDependencyVO;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoleServiceTests {

    @Test
    void permissionWorkspaceOnlyReturnsAssignableAndPreviouslyGrantedOptions() {
        var mapper = mock(RoleMapper.class);
        var defaults = mock(RoleDefaultMapper.class);
        var grants = mock(RolePermissionMapper.class);
        var catalog = mock(PermissionService.class);
        var role = new RoleEntity();
        role.setId(10L);
        when(mapper.selectById(10L)).thenReturn(role);
        when(defaults.isDefaultRole(10L)).thenReturn(true);
        when(grants.selectPermissionIds(10L)).thenReturn(List.of(21L));
        var ordinary = new PermissionSelectVO();
        ordinary.setId(20L);
        var previouslyGranted = new PermissionSelectVO();
        previouslyGranted.setId(21L);
        previouslyGranted.setAdministratorOnly(true);
        var restricted = new PermissionSelectVO();
        restricted.setId(22L);
        restricted.setAdministratorOnly(true);
        when(catalog.listAll()).thenReturn(List.of(ordinary, previouslyGranted, restricted));
        var unavailable = new RoleMenuDependencyVO();
        unavailable.setPermissionId(22L);
        unavailable.setGroupPermissionId(20L);
        when(grants.selectMenuDependencies()).thenReturn(List.of(unavailable));
        var service = new RoleService(mapper, defaults, grants, mock(RoleTxService.class),
                new RoleConverterImpl(), mock(DataScopeConfigurationService.class),
                mock(BusinessResourceRegistry.class), catalog);
        var workspace = service.permissionWorkspace(10L);
        assertEquals(true, workspace.isDefaultRole());
        assertEquals(List.of(21L), workspace.getPermissionIds());
        assertEquals(List.of(ordinary, previouslyGranted), workspace.getPermissions());
        assertEquals(List.of(), workspace.getMenuDependencies());
    }

    @Test
    void selectIncludesDescriptionForRoleAssignment() {
        RoleMapper mapper = mock(RoleMapper.class);
        RoleEntity role = new RoleEntity();
        role.setId(1L);
        role.setNumber("reviewer");
        role.setName("审核角色");
        role.setDescription("负责审核业务单据");
        Page<RoleEntity> page = new Page<>(1, 20);
        page.setTotal(1);
        page.setRecords(List.of(role));
        when(mapper.selectPage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(page);
        RoleService service = new RoleService(
                mapper, mock(RoleDefaultMapper.class),
                mock(RolePermissionMapper.class),
                mock(RoleTxService.class),
                new RoleConverterImpl(), mock(DataScopeConfigurationService.class),
                mock(BusinessResourceRegistry.class), mock(PermissionService.class));

        RoleSelectForm form = new RoleSelectForm();
        form.setPageNum(1);
        form.setPageSize(20);
        form.setKeyword("审核");
        form.setExcludedIds(List.of(2L));
        var result = service.select(form);

        assertEquals(1, result.getRecords().size());
        assertEquals("负责审核业务单据", result.getRecords().getFirst().getDescription());
    }

    @Test
    void assignDataScopesRejectsUndeclaredActionBeforeTransaction() {
        RoleTxService txService = mock(RoleTxService.class);
        BusinessResourceRegistry resourceRegistry = mock(BusinessResourceRegistry.class);
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR, "业务资源未声明该数据权限操作"))
                .when(resourceRegistry).requireConfigurableAction("test.document", "UNKNOWN");
        RoleService service = service(txService, resourceRegistry);
        RoleDataScopeAssignForm form = dataScopeForm("UNKNOWN");

        assertThrows(BizException.class, () -> service.assignDataScopes(form));

        verify(resourceRegistry).requireConfigurableAction("test.document", "UNKNOWN");
        verify(txService, never()).assignDataScopes(form);
    }

    @Test
    void keepsRetiredRulesWithoutAllowingNewGrants() {
        var txService = mock(RoleTxService.class);
        var registry = mock(BusinessResourceRegistry.class);
        var configuration = mock(DataScopeConfigurationService.class);
        var service = new RoleService(mock(RoleMapper.class), mock(RoleDefaultMapper.class), mock(RolePermissionMapper.class), txService,
                new RoleConverterImpl(), configuration, registry, mock(PermissionService.class));
        var form = dataScopeForm("RETIRED");
        when(configuration.roleRules(10L)).thenReturn(List.of(new DataScopeRuleSnapshot("test.document", "RETIRED", "ORG", List.of())));
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR, "未声明该操作")).when(registry).requireConfigurableAction("test.document", "RETIRED");
        service.assignDataScopes(form);
        verify(txService).assignDataScopes(form);
        form.getRules().getFirst().setScopeType("ALL");
        assertThrows(BizException.class, () -> service.assignDataScopes(form));
    }

    @Test
    void assignResourceDefaultStillValidatesDataScopeSupport() {
        RoleTxService txService = mock(RoleTxService.class);
        BusinessResourceRegistry resourceRegistry = mock(BusinessResourceRegistry.class);
        RoleService service = service(txService, resourceRegistry);
        RoleDataScopeAssignForm form = dataScopeForm(null);

        service.assignDataScopes(form);

        verify(resourceRegistry).dataScopeActions("test.document");
        verify(resourceRegistry, never()).requireConfigurableAction("test.document", null);
        verify(txService).assignDataScopes(form);
    }

    private RoleService service(RoleTxService txService, BusinessResourceRegistry resourceRegistry) {
        return new RoleService(
                mock(RoleMapper.class), mock(RoleDefaultMapper.class),
                mock(RolePermissionMapper.class),
                txService,
                new RoleConverterImpl(), mock(DataScopeConfigurationService.class),
                resourceRegistry, mock(PermissionService.class));
    }

    private RoleDataScopeAssignForm dataScopeForm(String action) {
        RoleDataScopeRuleForm rule = new RoleDataScopeRuleForm();
        rule.setResourceType("test.document");
        rule.setAction(action);
        rule.setScopeType("ORG");
        RoleDataScopeAssignForm form = new RoleDataScopeAssignForm();
        form.setRoleId(10L);
        form.setExpectedDefaultRole(false);
        form.setVersion(1);
        form.setDefaultDataScope("SELF");
        form.setRules(List.of(rule));
        return form;
    }
}
