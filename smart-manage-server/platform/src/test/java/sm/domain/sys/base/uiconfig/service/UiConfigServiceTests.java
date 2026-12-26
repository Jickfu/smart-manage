package sm.domain.sys.base.uiconfig.service;

import java.lang.reflect.RecordComponent;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import jakarta.validation.Validation;

import cn.dev33.satoken.annotation.SaIgnore;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.uiconfig.controller.UiConfigController;
import sm.domain.sys.base.uiconfig.converter.UiConfigConverter;
import sm.domain.sys.base.uiconfig.mapper.UiConfigMapper;
import sm.domain.sys.base.uiconfig.model.entity.UiConfigEntity;
import sm.domain.sys.base.uiconfig.model.form.UiConfigSaveForm;
import sm.domain.sys.base.uiconfig.model.vo.UiConfigLoginVO;
import sm.system.exception.BizException;
import sm.system.security.authorization.PersonalSessionAllowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UiConfigServiceTests {

    private final UiConfigMapper mapper = mock(UiConfigMapper.class);
    private final UiConfigTxService txService = mock(UiConfigTxService.class);
    private final UiConfigConverter converter = Mappers.getMapper(UiConfigConverter.class);
    private final AttachmentService attachmentService = mock(AttachmentService.class);
    private final UiConfigService service = new UiConfigService(
            mapper, txService, converter, attachmentService);

    @Test
    void loginAndWorkspaceExposeOnlyTheirDisplayFields() {
        UiConfigEntity config = config(100L, 11L);
        config.setPageTitle("管理台");
        config.setWatermarkContent("内部资料");
        config.setUpdateTime(LocalDateTime.of(2026, 1, 1, 8, 0));
        AttachmentReference attachment = new AttachmentReference();
        attachment.setId(11L);
        when(mapper.selectList(null)).thenReturn(List.of(config));
        when(attachmentService.listByIds(List.of(11L))).thenReturn(List.of(attachment));

        UiConfigLoginVO login = service.getLoginConfig();
        assertEquals("管理台", login.pageTitle());
        assertEquals("/sys/base/ui-config/image/login-banner?v=1767225600000", login.loginBanner());
        assertEquals(List.of("pageTitle", "systemName", "loginBanner", "loginLogo"),
                Arrays.stream(UiConfigLoginVO.class.getRecordComponents()).map(RecordComponent::getName).toList());
        var workspace = service.getWorkspaceConfig();
        assertEquals("内部资料", workspace.watermarkContent());
        assertEquals("管理台", workspace.pageTitle());
        assertEquals(11L, service.singleton().getLoginBannerAttachmentId());
    }

    @Test
    void workspaceIncludesPersonalSessionsButRequiresLogin() throws ReflectiveOperationException {
        var workspace = UiConfigController.class.getMethod("workspace");
        assertTrue(workspace.isAnnotationPresent(PersonalSessionAllowed.class));
        assertFalse(workspace.isAnnotationPresent(SaIgnore.class));
        assertTrue(UiConfigController.class.getMethod("active").isAnnotationPresent(SaIgnore.class));
    }

    @Test
    void brandTextRespectsColumnLengths() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (String field : List.of("pageTitle", "systemName")) {
                assertTrue(validator.validateValue(UiConfigSaveForm.class, field, "文".repeat(200)).isEmpty());
                assertFalse(validator.validateValue(UiConfigSaveForm.class, field, "文".repeat(201)).isEmpty());
                assertFalse(validator.validateValue(UiConfigSaveForm.class, field, " ").isEmpty());
            }
        }
    }

    @Test
    void activeImageOnlyReturnsConfiguredAggregateAttachment() {
        UiConfigEntity config = config(100L, 11L);
        AttachmentEntity attachment = new AttachmentEntity();
        when(mapper.selectList(null)).thenReturn(List.of(config));
        when(attachmentService.requireAggregateAttachment(11L, "sys.base.ui-config", "100"))
                .thenReturn(attachment);

        assertSame(attachment, service.requireActiveImage("login-banner"));
    }

    @Test
    void rejectsUnknownPublicImageType() {
        when(mapper.selectList(null)).thenReturn(List.of(config(100L, 11L)));

        assertThrows(BizException.class, () -> service.requireActiveImage("unknown"));
    }

    private UiConfigEntity config(Long id, Long loginBannerAttachmentId) {
        UiConfigEntity config = new UiConfigEntity();
        config.setId(id);
        config.setLoginBannerAttachmentId(loginBannerAttachmentId);
        return config;
    }
}
