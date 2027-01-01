package sm.domain.sys.base.menu.service;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mapstruct.factory.Mappers;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.domain.mapper.DomainMapper;
import sm.domain.sys.base.domain.model.entity.DomainEntity;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.model.entity.FeatureEntity;
import sm.domain.sys.base.menu.converter.MenuConverter;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.menu.model.enums.ExternalOpenModeEnum;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;
import sm.domain.sys.base.menu.model.form.MenuOptionForm;
import sm.domain.sys.base.menu.model.form.MenuTreeListForm;
import sm.domain.sys.base.menu.model.vo.MenuAppInfoVO;
import sm.domain.sys.base.menu.model.vo.MenuCatalogNodeVO;
import sm.domain.sys.base.menu.model.vo.MenuDetailVO;
import sm.domain.sys.base.menu.model.vo.MenuReferenceVO;
import sm.domain.sys.base.menu.model.vo.MenuTreeVO;
import sm.domain.sys.base.menu.model.vo.MenuVO;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.permission.model.entity.PermissionEntity;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MenuServiceTests {
    private final CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
    private final MenuMapper mapper = mock(MenuMapper.class);
    private final AppMapper appMapper = mock(AppMapper.class);
    private final DomainMapper domainMapper = mock(DomainMapper.class);
    private final FeatureMapper featureMapper = mock(FeatureMapper.class);
    private final PermissionMapper permissionMapper = mock(PermissionMapper.class);
    private final MenuTxService txService = mock(MenuTxService.class);
    private final MenuConverter converter = Mappers.getMapper(MenuConverter.class);
    private final MenuService service = new MenuService(currentUserContext, mapper,
            new sm.domain.sys.base.app.service.AppReferenceService(appMapper),
            new sm.domain.sys.base.domain.service.DomainReferenceService(domainMapper),
            new sm.domain.sys.base.feature.service.FeatureReferenceService(featureMapper),
            new sm.domain.sys.base.permission.service.PermissionReferenceService(permissionMapper),
            txService, converter);

    @Test
    void detailAssemblesReferenceObjectsForEditForm() {
        MenuEntity entity = menu(101L, 20L, 100L, MenuLevelEnum.PAGE, "用户", "/sys/base/user");
        entity.setPermissionId(30L);
        entity.setFeatureId(40L);
        FeatureEntity feature = new FeatureEntity();
        feature.setId(40L);
        feature.setVisible(false);
        feature.setFeatureKey("sys/base/user");
        feature.setCustomName("人员维护");
        MenuEntity parent = menu(100L, 20L, 0L, MenuLevelEnum.CATEGORY, "基础设置", null);
        parent.setNumber("base");
        AppEntity app = new AppEntity();
        app.setId(20L);
        app.setNumber("sys");
        app.setName("系统管理");
        PermissionEntity permission = new PermissionEntity();
        permission.setId(30L);
        permission.setNumber("sys:user:view");
        permission.setName("查看用户");

        when(mapper.selectById(101L)).thenReturn(entity);
        when(mapper.selectById(100L)).thenReturn(parent);
        when(appMapper.selectById(20L)).thenReturn(app);
        when(permissionMapper.selectById(30L)).thenReturn(permission);
        when(featureMapper.selectById(40L)).thenReturn(feature);

        MenuDetailVO result = service.detail(101L);

        assertEquals("系统管理", result.getApp().getName());
        assertEquals("基础设置", result.getParent().getName());
        assertEquals("查看用户", result.getPermission().getName());
        assertEquals("sys/base/user", result.getFeature().getFeatureKey());
        assertEquals("人员维护", result.getFeature().getName());
    }

    @ParameterizedTest
    @CsvSource({"BILL,demo.office.travel,出差申请", "REPORT,demo.office.expense_summary,报销统计"})
    void publishedPageHasTheSameIdentityOnMenuCandidatesDetailAndWorkbench(String kind, String key, String title) {
        var form = new MenuOptionForm();
        form.setAppId(20L);
        var option = new MenuReferenceVO();
        option.setId(40L);
        option.setFeatureKey(key.replace('.', '/'));
        var page = new Page<MenuReferenceVO>(1, 10, 1);
        page.setRecords(List.of(option));
        var feature = new FeatureEntity();
        feature.setId(40L);
        feature.setFeatureKey(option.getFeatureKey());
        feature.setCustomName("自定义功能名");
        var menu = menu(101L, 20L, 0L, MenuLevelEnum.PAGE, "自定义菜单名", "/" + option.getFeatureKey());
        menu.setFeatureId(feature.getId());
        menu.setComponent(feature.getFeatureKey());
        menu.setTargetType(MenuTargetTypeEnum.INTERNAL_PAGE);
        when(mapper.selectFeatureOptions(any(), any())).thenReturn(page);
        when(mapper.selectById(101L)).thenReturn(menu);
        when(mapper.selectAppInfo(20L)).thenReturn(new MenuAppInfoVO());
        when(mapper.selectUserMenus(any(), any(), any(), anyBoolean())).thenReturn(List.of(menu));
        when(mapper.publishedPages(20L)).thenReturn(List.of(new MenuMapper.PublishedPage(40L, key, title, kind)));
        when(appMapper.selectById(20L)).thenReturn(new AppEntity());
        when(featureMapper.selectById(40L)).thenReturn(feature);

        var candidate = service.featureOptions(form).getRecords().getFirst();
        var detail = service.detail(101L).getFeature();
        var workbench = service.getUserMenusByAppId(1L, 20L).getRoutes().getFirst();

        assertEquals("BILL".equals(kind) ? key : null, candidate.getBillObjectKey());
        assertEquals("BILL".equals(kind) ? title : null, candidate.getBillName());
        assertEquals("REPORT".equals(kind) ? key : null, candidate.getReportKey());
        assertEquals("REPORT".equals(kind) ? title : null, candidate.getReportName());
        assertEquals("自定义功能名", detail.getName());
        assertEquals(candidate.getBillObjectKey(), detail.getBillObjectKey());
        assertEquals(candidate.getBillName(), detail.getBillName());
        assertEquals(candidate.getReportKey(), detail.getReportKey());
        assertEquals(candidate.getReportName(), detail.getReportName());
        assertEquals("自定义菜单名", workbench.getName());
        assertEquals(candidate.getBillObjectKey(), workbench.getBillObjectKey());
        assertEquals(candidate.getBillName(), workbench.getBillName());
        assertEquals(candidate.getReportKey(), workbench.getReportKey());
        assertEquals(candidate.getReportName(), workbench.getReportName());
    }

    @Test
    void editOptionsRequireAnApplicationAndAnUnambiguousPermissionOwner() {
        var form = new MenuOptionForm();
        assertThrows(BizException.class, () -> service.featureOptions(form));
        assertThrows(BizException.class, () -> service.parentOptions(form));
        assertThrows(BizException.class, () -> service.permissionOptions(form));
        form.setAppId(31L);
        assertThrows(BizException.class, () -> service.permissionOptions(form));
        form.setFeatureId(40L);
        form.setAppLevel(true);
        assertThrows(BizException.class, () -> service.permissionOptions(form));
        verify(mapper, never()).selectPermissionOptions(any(), any());
    }

    @Test
    void treeListReturnsMatchedPageWithParentGroupAndAppName() {
        AppEntity app = new AppEntity();
        app.setId(20L);
        app.setDomainId(10L);
        app.setName("系统管理");
        when(appMapper.selectList(null)).thenReturn(List.of(app));

        MenuEntity group = menu(100L, 20L, 0L, MenuLevelEnum.CATEGORY, "基础设置", null);
        group.setVersion(3);
        MenuEntity page = menu(101L, 20L, 100L, MenuLevelEnum.PAGE, "用户", "/sys/base/user");
        MenuEntity disabled = menu(102L, 20L, 100L, MenuLevelEnum.PAGE, "角色", "/sys/base/role");
        disabled.setEnabled(false);
        when(mapper.selectList(any())).thenReturn(List.of(group, page, disabled));

        MenuTreeListForm form = new MenuTreeListForm();
        form.setDomainId(10L);
        form.setKeyword("用户");

        List<MenuTreeVO> result = service.listTree(form);

        assertEquals(1, result.size());
        assertEquals("系统管理", result.getFirst().getAppName());
        assertEquals(1, result.getFirst().getChildren().size());
        assertEquals("用户", result.getFirst().getChildren().getFirst().getName());
        assertEquals(3, result.getFirst().getVersion());
        assertTrue(result.getFirst().isContextOnly());
        assertEquals(2, result.getFirst().getChildCount());
        assertFalse(result.getFirst().getChildren().getFirst().isContextOnly());
        assertEquals(0, result.getFirst().getChildren().getFirst().getChildCount());
        form.setKeyword("MENU_101");
        assertEquals(101L, service.listTree(form).getFirst().getChildren().getFirst().getId());
        form.setKeyword("基础设置");
        var groupOnly = service.listTree(form).getFirst();
        assertFalse(groupOnly.isContextOnly());
        assertTrue(groupOnly.getChildren().isEmpty());
        assertEquals(2, groupOnly.getChildCount());

        form.setKeyword(null);
        form.setFilters("""
                [{"field":"enabled","operator":"IN","values":[false]}]
                """);
        var disabledOnly = service.listTree(form).getFirst();
        assertTrue(disabledOnly.isContextOnly());
        assertEquals(102L, disabledOnly.getChildren().getFirst().getId());
        form.setFilters("""
                [{"field":"level","operator":"IN","values":["PAGE"]}]
                """);
        assertTrue(service.listTree(form).getFirst().isContextOnly());
        form.setFilters(null);
        var all = service.listTree(form).getFirst();
        assertFalse(all.isContextOnly());
        assertEquals(2, all.getChildren().size());
        assertEquals(2, service.listByApp(20L).getFirst().getChildCount());
        form.setAppId(20L);
        form.setDomainId(11L);
        assertTrue(service.listTree(form).isEmpty());
    }

    @Test
    void treeListReturnsRootPageWithoutSyntheticGroup() {
        AppEntity app = new AppEntity();
        app.setId(32L);
        app.setName("任务调度");
        when(appMapper.selectList(null)).thenReturn(List.of(app));

        MenuEntity page = menu(201L, 32L, 0L, MenuLevelEnum.PAGE, "定时任务", "/sys/scheduler/job");
        when(mapper.selectList(any())).thenReturn(List.of(page));

        List<MenuTreeVO> result = service.listTree(new MenuTreeListForm());

        assertEquals(1, result.size());
        assertEquals("定时任务", result.getFirst().getName());
        assertEquals("任务调度", result.getFirst().getAppName());
    }

    @Test
    void featureScopeReturnsOnlyFeaturePagesAndTheirParentGroups() {
        AppEntity app = new AppEntity();
        app.setId(31L);
        app.setName("系统建模");
        FeatureEntity selectedFeature = new FeatureEntity();
        selectedFeature.setId(501L);
        selectedFeature.setAppId(31L);
        when(featureMapper.selectById(501L)).thenReturn(selectedFeature);
        when(appMapper.selectList(null)).thenReturn(List.of(app));

        MenuEntity group = menu(100L, 31L, 0L, MenuLevelEnum.CATEGORY, "平台结构", null);
        MenuEntity selectedPage = menu(101L, 31L, 100L, MenuLevelEnum.PAGE, "菜单管理", "/menu");
        selectedPage.setFeatureId(501L);
        MenuEntity unrelatedPage = menu(102L, 31L, 100L, MenuLevelEnum.PAGE, "应用管理", "/app");
        unrelatedPage.setFeatureId(502L);
        when(mapper.selectList(any())).thenReturn(List.of(group, selectedPage, unrelatedPage));
        MenuTreeListForm form = new MenuTreeListForm();
        form.setFeatureId(501L);

        List<MenuTreeVO> result = service.listTree(form);

        assertEquals(1, result.size());
        assertEquals(1, result.getFirst().getChildren().size());
        assertEquals("菜单管理", result.getFirst().getChildren().getFirst().getName());
        assertTrue(result.getFirst().isContextOnly());
        assertEquals(2, result.getFirst().getChildCount());
        form.setKeyword("平台结构");
        assertTrue(service.listTree(form).isEmpty());
    }

    @Test
    void catalogReturnsDomainAndApplicationHierarchy() {
        DomainEntity domain = new DomainEntity();
        domain.setId(4L);
        domain.setNumber("sys");
        domain.setName("系统服务");
        AppEntity app = new AppEntity();
        app.setId(31L);
        app.setDomainId(4L);
        app.setNumber("base");
        app.setName("系统建模");
        when(domainMapper.selectList(null)).thenReturn(List.of(domain));
        when(appMapper.selectList(null)).thenReturn(List.of(app));

        List<MenuCatalogNodeVO> result = service.catalog();

        assertEquals("DOMAIN", result.getFirst().getType());
        assertEquals("APPLICATION", result.getFirst().getChildren().getFirst().getType());
        assertEquals("系统建模", result.getFirst().getChildren().getFirst().getName());
        assertEquals(0, result.getFirst().getChildren().getFirst().getChildren().size());
    }

    @Test
    void userMenuReturnsRootPageWithoutSyntheticGroup() {
        MenuAppInfoVO appInfo = new MenuAppInfoVO();
        appInfo.setAppName("测试应用");
        appInfo.setAppNumber("test-app");
        appInfo.setDomainNumber("test");
        MenuEntity page = menu(
                301L, 430000000000000002L, 0L, MenuLevelEnum.PAGE, "测试单据",
                "/test/document");
        when(mapper.selectAppInfo(430000000000000002L)).thenReturn(appInfo);
        when(mapper.selectUserMenus(any(), any(), any(), anyBoolean())).thenReturn(List.of(page));

        MenuVO result = service.getUserMenusByAppId(1L, 430000000000000002L);

        assertEquals(1, result.getRoutes().size());
        assertEquals("menu_301", result.getRoutes().getFirst().getNumber());
        assertEquals("测试单据", result.getRoutes().getFirst().getName());
    }

    @Test
    void userMenuPrunesOnlyGroupsWithNoVisiblePagesAndKeepsAppHome() {
        MenuAppInfoVO app = new MenuAppInfoVO();
        app.setAppNumber("base");
        app.setDomainNumber("sys");
        when(mapper.selectAppInfo(31L)).thenReturn(app);
        var emptyGroup = menu(100L, 31L, 0L, MenuLevelEnum.CATEGORY, "空分组", null);
        var group = menu(200L, 31L, 0L, MenuLevelEnum.CATEGORY, "系统配置", null);
        var page = menu(201L, 31L, 200L, MenuLevelEnum.PAGE, "密码策略", "/sys/base/password");
        var orphan = menu(301L, 31L, 300L, MenuLevelEnum.PAGE, "无权查看分组的页面", "/hidden");
        when(mapper.selectUserMenus(any(), any(), any(), anyBoolean()))
                .thenReturn(List.of(emptyGroup, group, page, orphan))
                .thenReturn(List.of(emptyGroup, orphan));
        var withPages = service.getUserMenusByAppId(1L, 31L);
        assertEquals(1, withPages.getRoutes().size());
        assertEquals(201L, withPages.getRoutes().getFirst().getRoutes().getFirst().getId());
        var homeOnly = service.getUserMenusByAppId(1L, 31L);
        assertTrue(homeOnly.getRoutes().isEmpty());
        assertEquals("/sys/base/home", homeOnly.getPath());
    }

    @Test
    void unavailableApplicationOrDomainStopsBothMenuLookups() {
        AppEntity app = new AppEntity();
        app.setId(31L);
        app.setEnabled(true);
        when(appMapper.selectOne(any())).thenReturn(app);

        assertEquals(List.of(), service.getUserMenusByAppId(1L, 31L).getRoutes());
        assertEquals(List.of(), service.getUserMenusByAppNumber(1L, "base").getRoutes());
        verify(mapper, never()).selectUserMenus(any(), any(), any(), anyBoolean());
    }

    @Test
    void userMenuReturnsExternalLinkNavigationFields() {
        MenuEntity page = menu(
                401L, 31L, 0L, MenuLevelEnum.PAGE, "外部首页", null);
        page.setTargetType(MenuTargetTypeEnum.EXTERNAL_LINK);
        page.setExternalUrl("https://x.com/home");
        page.setExternalOpenMode(ExternalOpenModeEnum.NEW_TAB);
        when(mapper.selectAppInfo(31L)).thenReturn(new MenuAppInfoVO());
        when(mapper.selectUserMenus(any(), any(), any(), anyBoolean())).thenReturn(List.of(page));

        MenuVO result = service.getUserMenusByAppId(1L, 31L);

        MenuVO externalMenu = result.getRoutes().getFirst();
        assertEquals(401L, externalMenu.getId());
        assertEquals(MenuTargetTypeEnum.EXTERNAL_LINK, externalMenu.getTargetType());
        assertEquals("https://x.com/home", externalMenu.getExternalUrl());
        assertEquals(ExternalOpenModeEnum.NEW_TAB, externalMenu.getExternalOpenMode());
    }

    private MenuEntity menu(
            Long id, Long appId, Long parentId, MenuLevelEnum level, String name, String path) {
        MenuEntity entity = new MenuEntity();
        entity.setId(id);
        entity.setNumber("menu_" + id);
        entity.setAppId(appId);
        entity.setParentId(parentId);
        entity.setLevel(level);
        entity.setName(name);
        entity.setPath(path);
        entity.setSort(1);
        entity.setEnabled(true);
        return entity;
    }

}
