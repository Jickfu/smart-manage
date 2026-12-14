package sm.domain.sys.base.permission.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.permission.model.entity.PermissionEntity;
import sm.domain.sys.base.permission.model.form.PermissionSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PermissionTxServiceTests {
    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 10L)
    void boundApplicationAndFeaturePermissionsCannotMoveToAnotherFeature(Long featureId) {
        var mapper = mock(PermissionMapper.class);
        var service = new PermissionTxService(mapper, mock(FeatureReferenceService.class));
        var existing = new PermissionEntity();
        existing.setId(1L);
        existing.setVersion(2);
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
