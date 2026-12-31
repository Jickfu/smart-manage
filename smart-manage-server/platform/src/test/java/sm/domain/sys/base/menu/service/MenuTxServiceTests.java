package sm.domain.sys.base.menu.service;

import java.util.List;
import java.util.Set;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.model.entity.FeatureEntity;
import sm.domain.sys.base.menu.contract.MenuOwnership;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.menu.model.enums.ExternalOpenModeEnum;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.menu.model.form.MenuStatusForm;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.permission.model.entity.PermissionEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MenuTxServiceTests {
    private final CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
    private final MenuMapper mapper = mock(MenuMapper.class);
    private final MenuOwnership ownership = mock(MenuOwnership.class);
    private final PermissionMapper permissionMapper = mock(PermissionMapper.class);
    private final FeatureMapper featureMapper = mock(FeatureMapper.class);
    private final MenuTxService txService = new MenuTxService(new MenuWriter(currentUserContext, mapper,
            new sm.domain.sys.base.permission.service.PermissionReferenceService(permissionMapper),
            new sm.domain.sys.base.feature.service.FeatureReferenceService(featureMapper), new MenuPageCatalog(), ownership), mock(AppReferenceService.class));

    @Test
    void menuFormLengthsAndVersionedCommandsAreValidatedBeforeWriting() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var form = validEditForm();
            form.setNumber("a".repeat(255));
            form.setName("名".repeat(255));
            form.setIcon("标".repeat(255));
            form.setComponent("键".repeat(512));
            form.setPath("路".repeat(512));
            form.setDescription("述".repeat(512));
            assertEquals(0, validator.validate(form).size());
            form.setNumber(form.getNumber() + "a");
            form.setName(form.getName() + "名");
            form.setIcon(form.getIcon() + "标");
            form.setComponent(form.getComponent() + "键");
            form.setPath(form.getPath() + "路");
            form.setDescription(form.getDescription() + "述");
            assertEquals(6, validator.validate(form).size());
            assertEquals(1, validator.validate(new MenuStatusForm(List.of(new MenuCommandForm(1L, null)))).size());
            assertEquals(1, validator.validate(new MenuStatusForm(List.of())).size());
        }
    }

    @Test
    void newOrReassignedMenusCannotReferenceHiddenFeatures() {
        var form = validExternalLinkForm("https://example.test");
        var hidden = new FeatureEntity();
        hidden.setVisible(false);
        hidden.setId(form.getFeatureId());
        hidden.setAppId(form.getAppId());
        when(featureMapper.selectForShare(form.getFeatureId())).thenReturn(hidden);
        assertThrows(BizException.class, () -> txService.save(form));

        var existing = menu(1L, 0, true);
        existing.setLevel(MenuLevelEnum.PAGE);
        existing.setNumber(form.getNumber());
        existing.setFeatureId(101L);
        form.setId(existing.getId());
        form.setVersion(existing.getVersion());
        when(mapper.selectForUpdate(List.of(existing.getId()))).thenReturn(List.of(existing));
        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).insert(any(MenuEntity.class));
        verify(mapper, never()).updateAllColumns(any());
        existing.setFeatureId(form.getFeatureId());
        when(mapper.updateAllColumns(any())).thenReturn(1);
        assertEquals(existing.getId(), txService.save(form));
    }

    @Test
    void installedGroupCannotBeDeletedReassignedOrReboundButCanBeRenamed() {
        var form = validEditForm();
        form.setVersion(2);
        var group = menu(form.getId(), form.getVersion(), true);
        group.setAppId(form.getAppId());
        group.setNumber(form.getNumber());
        group.setLevel(form.getLevel());
        group.setPermissionId(form.getPermissionId());
        when(mapper.selectForUpdate(List.of(group.getId()))).thenReturn(List.of(group));
        when(ownership.installedMenuIds(group.getAppId())).thenReturn(Set.of(group.getId()));
        var command = new MenuCommandForm(group.getId(), group.getVersion());
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> txService.deleteById(command)).getCode());
        form.setAppId(32L);
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> txService.save(form)).getCode());
        form.setAppId(group.getAppId());
        form.setPermissionId(201L);
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> txService.save(form)).getCode());
        verify(mapper, never()).deleteById(group.getId());
        verify(mapper, never()).updateAllColumns(any());
        form.setPermissionId(group.getPermissionId());
        form.setName("本地名称");
        when(mapper.updateAllColumns(group)).thenReturn(1);
        assertEquals(group.getId(), txService.save(form));
        assertEquals("本地名称", group.getName());
    }

    @Test
    void staleVersionCannotOverwriteMenu() {
        MenuEntity entity = new MenuEntity();
        entity.setId(1L);
        entity.setVersion(2);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(entity));
        MenuSaveForm form = validEditForm();
        form.setVersion(1);

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).updateAllColumns(any());
    }

    @Test
    void concurrentUpdateReturningZeroIsConflict() {
        MenuEntity entity = new MenuEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setNumber("menu_management");
        entity.setEnabled(true);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(entity));
        when(mapper.updateAllColumns(any())).thenReturn(0);
        MenuSaveForm form = validEditForm();
        form.setVersion(2);

        assertThrows(BizException.class, () -> txService.save(form));
    }

    @Test
    void menuWithChildrenCannotBeDeleted() {
        MenuEntity entity = new MenuEntity();
        entity.setId(1L);
        entity.setVersion(0);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(entity));
        when(mapper.selectCount(any())).thenReturn(1L);

        var error = assertThrows(BizException.class, () -> txService.deleteById(new MenuCommandForm(1L, 0)));
        assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), error.getCode());
        verify(mapper, never()).deleteById(1L);
    }

    @Test
    void staleVersionRejectsDeletionAndEntireBatchEvenForAnUnchangedTarget() {
        var changed = menu(1L, 2, true);
        var unchanged = menu(2L, 3, false);
        var stale = new MenuCommandForm(2L, 2);
        when(mapper.selectForUpdate(List.of(2L))).thenReturn(List.of(unchanged));
        when(mapper.selectForUpdate(List.of(1L, 2L))).thenReturn(List.of(changed, unchanged));

        var deletion = assertThrows(BizException.class, () -> txService.deleteById(stale));
        var batch = assertThrows(BizException.class, () -> txService.updateEnabled(List.of(new MenuCommandForm(1L, 2), stale), false));

        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), deletion.getCode());
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), batch.getCode());
        verify(mapper, never()).deleteById(2L);
        verify(mapper, never()).updateEnabled(any(), anyBoolean(), any(), any());
    }

    @Test
    void statusChangeUpdatesOnlyChangedRowsAndChecksAffectedCount() {
        var changed = menu(1L, 2, true);
        var unchanged = menu(2L, 3, false);
        var commands = List.of(new MenuCommandForm(2L, 3), new MenuCommandForm(1L, 2));
        when(mapper.selectForUpdate(List.of(2L, 1L))).thenReturn(List.of(changed, unchanged));
        when(currentUserContext.isLogin()).thenReturn(true);
        when(currentUserContext.getUserId()).thenReturn(31L);
        when(mapper.updateEnabled(eq(List.of(changed)), eq(false), any(), eq(31L))).thenReturn(1, 0);

        txService.updateEnabled(commands, false);
        var conflict = assertThrows(BizException.class, () -> txService.updateEnabled(commands, false));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), conflict.getCode());
    }

    @Test
    void rejectsMissingOrRepeatedTargetsWithoutUpdatingOtherMenus() {
        var item = new MenuCommandForm(1L, 0);
        assertThrows(BizException.class, () -> txService.updateEnabled(List.of(item, item), true));
        assertThrows(BizException.class, () -> txService.deleteById(new MenuCommandForm(1L, null)));
        var missing = assertThrows(BizException.class, () -> txService.updateEnabled(List.of(item), false));
        assertEquals(ResultEnum.NOT_FOUND.getCode(), missing.getCode());
        verify(mapper, never()).updateEnabled(any(), anyBoolean(), any(), any());
    }

    private MenuEntity menu(Long id, int version, boolean enabled) {
        var menu = new MenuEntity();
        menu.setId(id);
        menu.setVersion(version);
        menu.setEnabled(enabled);
        return menu;
    }

    @ParameterizedTest
    @EnumSource(MenuLevelEnum.class)
    void groupWithChildrenCannotChangeLevelOrApplication(MenuLevelEnum nextLevel) {
        MenuSaveForm form = nextLevel == MenuLevelEnum.PAGE
                ? validExternalLinkForm("https://example.test")
                : validEditForm();
        form.setId(1L);
        form.setVersion(2);
        MenuEntity group = new MenuEntity();
        group.setId(1L);
        group.setVersion(2);
        group.setNumber(form.getNumber());
        group.setLevel(MenuLevelEnum.CATEGORY);
        group.setAppId(nextLevel == MenuLevelEnum.PAGE ? 31L : 32L);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(group));
        when(mapper.selectCount(any())).thenReturn(1L);

        var error = assertThrows(BizException.class, () -> txService.save(form));

        assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), error.getCode());
        verify(mapper, never()).updateAllColumns(any());
    }

    @Test
    void menuNumberMustUseLowerSnakeCase() {
        MenuSaveForm form = validEditForm();
        form.setId(null);
        form.setNumber("User-Management");

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).updateAllColumns(any());
    }

    @Test
    void existingMenuNumberCannotBeChanged() {
        MenuEntity entity = new MenuEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setNumber("original_menu");
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(entity));
        MenuSaveForm form = validEditForm();
        form.setVersion(2);

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).updateAllColumns(any());
    }

    @Test
    void menuNumberMustBeUniqueWithinApplication() {
        MenuSaveForm form = validEditForm();
        form.setId(null);
        when(mapper.selectCount(any())).thenReturn(1L);

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).insert(any(MenuEntity.class));
    }

    @Test
    void menuPermissionMustBelongToSelectedFeature() {
        MenuSaveForm form = validEditForm();
        form.setId(null);
        form.setPermissionId(200L);
        PermissionEntity permission = new PermissionEntity();
        permission.setId(200L);
        permission.setFeatureId(101L);
        when(permissionMapper.selectForUpdate(200L)).thenReturn(permission);

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).insert(any(MenuEntity.class));
    }

    @Test
    void menuLevelsUseZeroAndOne() {
        assertEquals(0, MenuLevelEnum.CATEGORY.getCode());
        assertEquals(1, MenuLevelEnum.PAGE.getCode());
    }

    @Test
    void refusesMismatchedAndContextDependentComponentsBeforeWriting() {
        var feature = new FeatureEntity();
        feature.setId(100L);
        feature.setFeatureKey("sys/base/user");
        feature.setAppId(31L);
        feature.setVisible(true);
        when(featureMapper.selectForShare(100L)).thenReturn(feature);
        for (String component : List.of("sys/base/org", "sys/base/user/edit", "sys/base/user/role-assignment", "missing")) {
            var form = new MenuSaveForm();
            form.setNumber("user_target");
            form.setName("用户管理");
            form.setLevel(MenuLevelEnum.PAGE);
            form.setAppId(31L);
            form.setFeatureId(100L);
            form.setPermissionId(200L);
            form.setPath("/" + component);
            form.setComponent(component);
            form.setTargetType(MenuTargetTypeEnum.INTERNAL_PAGE);
            var error = assertThrows(BizException.class, () -> txService.save(form));
            assertEquals(ResultEnum.PARAM_ERROR.getCode(), error.getCode());
            org.junit.jupiter.api.Assertions.assertTrue(error.getMessage().contains("独立菜单入口"));
        }
        verify(mapper, never()).insert(any(MenuEntity.class));
    }

    @Test
    void rootPageMenuCanBeSavedWithoutAGroup() {
        MenuSaveForm form = new MenuSaveForm();
        form.setNumber("user_management");
        form.setName("用户管理");
        form.setLevel(MenuLevelEnum.PAGE);
        form.setParentId(0L);
        form.setAppId(31L);
        form.setFeatureId(100L);
        form.setPermissionId(200L);
        form.setPath("/sys/base/user");
        form.setComponent("sys/base/user");
        form.setTargetType(MenuTargetTypeEnum.INTERNAL_PAGE);

        FeatureEntity feature = new FeatureEntity();
        feature.setId(100L);
        feature.setFeatureKey("sys/base/user");
        feature.setAppId(31L);
        PermissionEntity permission = new PermissionEntity();
        permission.setId(200L);
        permission.setFeatureId(100L);
        feature.setVisible(true);
        when(featureMapper.selectForShare(100L)).thenReturn(feature);
        when(permissionMapper.selectForUpdate(200L)).thenReturn(permission);
        when(mapper.insert(any(MenuEntity.class))).thenReturn(1);

        txService.save(form);

        verify(mapper).insert(any(MenuEntity.class));
    }

    @Test
    void externalLinkMenuSupportsHttpAndIframe() {
        MenuSaveForm form = validExternalLinkForm("http://internal.example.test/home");
        when(mapper.insert(any(MenuEntity.class))).thenReturn(1);

        txService.save(form);

        ArgumentCaptor<MenuEntity> entityCaptor = ArgumentCaptor.forClass(MenuEntity.class);
        verify(mapper).insert(entityCaptor.capture());
        MenuEntity saved = entityCaptor.getValue();
        assertEquals(MenuTargetTypeEnum.EXTERNAL_LINK, saved.getTargetType());
        assertEquals("http://internal.example.test/home", saved.getExternalUrl());
        assertEquals(ExternalOpenModeEnum.IFRAME, saved.getExternalOpenMode());
        assertNull(saved.getPath());
        assertNull(saved.getComponent());
    }

    @Test
    void externalLinkMenuRejectsExecutableProtocol() {
        MenuSaveForm form = validExternalLinkForm("javascript:alert(1)");

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).insert(any(MenuEntity.class));
    }

    @Test
    void internalPageMenuRequiresComponent() {
        MenuSaveForm form = validExternalLinkForm("https://example.test");
        form.setTargetType(MenuTargetTypeEnum.INTERNAL_PAGE);
        form.setPath("/sys/base/menu");
        form.setComponent(null);

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).insert(any(MenuEntity.class));
    }

    @Test
    void pageMenuParentMustBeAGroupInTheSameApplication() {
        MenuSaveForm form = new MenuSaveForm();
        form.setNumber("user_management");
        form.setName("用户管理");
        form.setLevel(MenuLevelEnum.PAGE);
        form.setParentId(300L);
        form.setAppId(31L);
        form.setFeatureId(100L);
        form.setPermissionId(200L);
        form.setPath("/sys/base/user");
        MenuEntity otherApplicationGroup = new MenuEntity();
        otherApplicationGroup.setId(300L);
        otherApplicationGroup.setAppId(32L);
        otherApplicationGroup.setLevel(MenuLevelEnum.CATEGORY);
        when(mapper.selectForUpdate(List.of(300L))).thenReturn(List.of(otherApplicationGroup));

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).insert(any(MenuEntity.class));
    }

    @Test
    void categoryMenuCannotBelongToAFeature() {
        MenuSaveForm form = validEditForm();
        form.setId(null);
        form.setFeatureId(100L);

        assertThrows(BizException.class, () -> txService.save(form));
        verify(mapper, never()).insert(any(MenuEntity.class));
    }

    private MenuSaveForm validEditForm() {
        MenuSaveForm form = new MenuSaveForm();
        form.setId(1L);
        form.setNumber("menu_management");
        form.setName("菜单");
        form.setLevel(MenuLevelEnum.CATEGORY);
        form.setAppId(31L);
        form.setPermissionId(200L);
        PermissionEntity permission = new PermissionEntity();
        permission.setId(200L);
        permission.setAppId(31L);
        when(permissionMapper.selectForUpdate(200L)).thenReturn(permission);
        return form;
    }

    private MenuSaveForm validExternalLinkForm(String externalUrl) {
        MenuSaveForm form = new MenuSaveForm();
        form.setNumber("external_home");
        form.setName("外部首页");
        form.setLevel(MenuLevelEnum.PAGE);
        form.setParentId(0L);
        form.setAppId(31L);
        form.setFeatureId(100L);
        form.setPermissionId(200L);
        form.setTargetType(MenuTargetTypeEnum.EXTERNAL_LINK);
        form.setExternalUrl(externalUrl);
        form.setExternalOpenMode(ExternalOpenModeEnum.IFRAME);
        FeatureEntity feature = new FeatureEntity();
        feature.setId(100L);
        feature.setAppId(31L);
        PermissionEntity permission = new PermissionEntity();
        permission.setId(200L);
        permission.setFeatureId(100L);
        feature.setVisible(true);
        when(featureMapper.selectForShare(100L)).thenReturn(feature);
        when(permissionMapper.selectForUpdate(200L)).thenReturn(permission);
        return form;
    }
}
