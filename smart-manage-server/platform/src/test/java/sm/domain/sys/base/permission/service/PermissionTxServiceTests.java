package sm.domain.sys.base.permission.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.permission.model.entity.PermissionEntity;
import sm.domain.sys.base.permission.model.form.PermissionSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PermissionTxServiceTests {
    @Test
    void systemAppPermissionCanOnlyBeRenamed() {
        var mapper = mock(PermissionMapper.class);
        var service = new PermissionTxService(new PermissionWriter(mapper, mock(FeatureReferenceService.class)), mock(AppReferenceService.class));
        var existing = new PermissionEntity();
        existing.setId(1L);
        existing.setAppId(31L);
        existing.setNumber("sys:base:access");
        existing.setSource("SYSTEM");
        existing.setVersion(1);
        when(mapper.selectForUpdate(1L)).thenReturn(existing);
        when(mapper.updateById(existing)).thenReturn(1);

        var form = new PermissionSaveForm();
        form.setId(1L);
        form.setAppId(31L);
        form.setName("应用名称");
        form.setNumber("sys:other:access");
        form.setVersion(1);
        assertThrows(BizException.class, () -> service.save(form));
        form.setNumber(existing.getNumber());
        form.setAppId(32L);
        assertThrows(BizException.class, () -> service.save(form));
        assertThrows(BizException.class, () -> service.deleteById(1L));
        verify(mapper, never()).deleteById(1L);
        verify(mapper, never()).updateById(existing);
        form.setAppId(31L);
        service.save(form);
        assertEquals("应用名称", existing.getName());
        verify(mapper).updateById(existing);
    }

    @Test
    void creationRequiresExactlyOneOwnerAndOnlyCreatesCustomPermissions() {
        var mapper = mock(PermissionMapper.class);
        var apps = mock(AppReferenceService.class);
        var service = new PermissionTxService(new PermissionWriter(mapper, mock(FeatureReferenceService.class)), apps);
        var form = new PermissionSaveForm();
        form.setName("应用分组");
        form.setNumber("test:group");
        assertThrows(BizException.class, () -> service.save(form));
        form.setAppId(31L);
        form.setFeatureId(1L);
        assertThrows(BizException.class, () -> service.save(form));
        form.setFeatureId(null);
        when(mapper.insert(any(PermissionEntity.class))).thenAnswer(invocation -> {
            PermissionEntity inserted = invocation.getArgument(0);
            assertEquals("CUSTOM", inserted.getSource());
            assertEquals(form.getNumber(), inserted.getNumber());
            assertEquals(31L, inserted.getAppId());
            inserted.setId(123L);
            return 1;
        });
        assertEquals(123L, service.save(form));
        verify(apps).requireForKeyShare(31L);
    }

    @Test
    void customPermissionCodeIsFixedAndRoleReferencesOnlyBlockOwnerChanges() {
        var mapper = mock(PermissionMapper.class);
        var service = new PermissionTxService(new PermissionWriter(mapper, mock(FeatureReferenceService.class)), mock(AppReferenceService.class));
        var existing = new PermissionEntity();
        existing.setId(1L);
        existing.setSource("CUSTOM");
        existing.setNumber("test:view");
        existing.setAppId(31L);
        existing.setVersion(1);
        when(mapper.selectForUpdate(1L)).thenReturn(existing);
        when(mapper.updateById(existing)).thenReturn(1);

        var form = new PermissionSaveForm();
        form.setId(1L);
        form.setVersion(1);
        form.setAppId(31L);
        form.setName("自定义名称");
        form.setNumber("test:edit");
        var error = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), error.getCode());

        when(mapper.hasRoleReference(1L)).thenReturn(true);
        form.setNumber("test:view");
        form.setAppId(32L);
        var conflict = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), conflict.getCode());
        verify(mapper, never()).updateById(existing);

        form.setAppId(31L);
        service.save(form);
        assertEquals("自定义名称", existing.getName());
        assertEquals("test:view", existing.getNumber());
        verify(mapper).updateById(existing);
    }

    @Test
    void boundAppPermissionCannotMoveBetweenApplications() {
        var mapper = mock(PermissionMapper.class);
        var service = new PermissionTxService(new PermissionWriter(mapper, mock(FeatureReferenceService.class)), mock(AppReferenceService.class));
        var existing = new PermissionEntity();
        existing.setId(1L);
        existing.setVersion(1);
        existing.setAppId(31L);
        existing.setSource("CUSTOM");
        existing.setNumber("menu:view");
        when(mapper.selectForUpdate(1L)).thenReturn(existing);
        when(mapper.hasMenuReference(1L)).thenReturn(true);
        var form = new PermissionSaveForm();
        form.setId(1L);
        form.setVersion(1);
        form.setAppId(32L);
        form.setNumber(existing.getNumber());
        var error = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), error.getCode());
        verify(mapper, never()).updateById(existing);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 10L)
    void boundApplicationAndFeaturePermissionsCannotMoveToAnotherFeature(Long featureId) {
        var mapper = mock(PermissionMapper.class);
        var service = new PermissionTxService(new PermissionWriter(mapper, mock(FeatureReferenceService.class)), mock(AppReferenceService.class));
        var existing = new PermissionEntity();
        existing.setId(1L);
        existing.setVersion(2);
        existing.setSource("CUSTOM");
        existing.setNumber("menu:view");
        existing.setFeatureId(featureId);
        existing.setAppId(featureId == null ? 31L : null);
        when(mapper.selectForUpdate(1L)).thenReturn(existing);
        when(mapper.hasMenuReference(1L)).thenReturn(true);

        var form = new PermissionSaveForm();
        form.setId(1L);
        form.setVersion(2);
        form.setName("菜单入口");
        form.setNumber("menu:view");
        form.setFeatureId(20L);

        var error = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), error.getCode());
        verify(mapper, never()).updateById(existing);
    }
}
