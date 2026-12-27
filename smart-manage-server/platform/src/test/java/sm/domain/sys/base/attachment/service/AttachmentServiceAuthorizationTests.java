package sm.domain.sys.base.attachment.service;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.controller.AttachmentController;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.model.entity.BizAttachmentEntity;
import sm.domain.sys.base.attachmentconfig.service.AttachmentConfigService;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.system.exception.BizException;
import sm.system.form.IdForm;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.authorization.PersonalSessionAllowed;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AttachmentServiceAuthorizationTests {
    private static final String RESOURCE_TYPE = "sys.base.ui-config";

    private final AttachmentMapper mapper = mock(AttachmentMapper.class);
    private final BizAttachmentMapper bizMapper = mock(BizAttachmentMapper.class);
    private final FileStorageServiceFactory storageFactory = mock(FileStorageServiceFactory.class);
    private final AttachmentTxService txService = mock(AttachmentTxService.class);
    private final CurrentOperatorProvider currentOperatorProvider = mock(CurrentOperatorProvider.class);
    private final BusinessResourceAccessPolicy policy = mock(BusinessResourceAccessPolicy.class);
    private final AttachmentConfigService attachmentConfigService = mock(AttachmentConfigService.class);
    private final UserMapper userMapper = mock(UserMapper.class);
    private final BusinessResourceRegistry registry = new BusinessResourceRegistry(List.of(registration()), attachmentConfigService);
    private final AttachmentWriter writer = mock(AttachmentWriter.class);
    private final SessionCredentialGuard sessionCredentialGuard = mock(SessionCredentialGuard.class);
    private final AttachmentService service = new AttachmentService(
            mapper, bizMapper, storageFactory, txService, writer, registry, currentOperatorProvider,
            new sm.domain.sys.base.user.service.UserReferenceService(userMapper), sessionCredentialGuard);

    @Test
    void personalDiscardRequiresOwnUploadSessionAndNeverAllowsActiveDeletion() throws Exception {
        assertTrue(AttachmentController.class.getMethod("delete", IdForm.class, String.class)
                .isAnnotationPresent(PersonalSessionAllowed.class));
        when(currentOperatorProvider.getCurrentUserIdOrNull()).thenReturn(10L);
        when(mapper.selectById(1L)).thenReturn(attachment(true, 10L));
        assertThrows(BizException.class, () -> service.delete(1L, "other"));
        when(mapper.selectById(1L)).thenReturn(attachment(false, 10L));
        doThrow(new BizException(sm.system.response.ResultEnum.PERMISSION_ERROR)).when(sessionCredentialGuard).requireOrganization();
        assertThrows(BizException.class, () -> service.delete(1L, "session"));
        verifyNoInteractions(txService, storageFactory);

        when(mapper.selectById(1L)).thenReturn(attachment(true, 10L));
        var storage = mock(FileStorageService.class);
        when(storageFactory.getService("LOCAL")).thenReturn(storage);
        when(txService.markPendingDelete(1L, "TEMP")).thenReturn(new AttachmentDeletionTarget(1L, "LOCAL", "asset/avatar.png"));
        service.delete(1L, "session");
        verify(storage).delete("asset/avatar.png");
    }

    @Test
    void temporaryAttachmentCanOnlyBeDownloadedByCreator() {
        AttachmentEntity attachment = attachment(true, 10L);
        when(mapper.selectById(1L)).thenReturn(attachment);
        when(currentOperatorProvider.getCurrentUserIdOrNull()).thenReturn(20L);

        assertThrows(BizException.class, () -> service.requireDownloadableAttachment(1L, "session"));
    }

    @Test
    void activeAttachmentDelegatesReadAuthorizationToBusinessResource() {
        AttachmentEntity attachment = attachment(false, 10L);
        BizAttachmentEntity mapping = new BizAttachmentEntity();
        mapping.setBizType(RESOURCE_TYPE);
        mapping.setBizId("100");
        mapping.setAttachmentId(1L);
        when(mapper.selectById(1L)).thenReturn(attachment);
        when(bizMapper.selectOne(any())).thenReturn(mapping);

        assertSame(attachment, service.requireDownloadableAttachment(1L, null));
        verify(policy).requireAllowed("100", BusinessResourceAction.READ);
    }

    @Test
    void directDownloadUrlIsCreatedOnlyAfterObjectAuthorization() {
        AttachmentEntity attachment = attachment(false, 10L);
        attachment.setStorageType("S3");
        attachment.setObjectKey("biz/private.pdf");
        BizAttachmentEntity mapping = new BizAttachmentEntity();
        mapping.setBizType(RESOURCE_TYPE);
        mapping.setBizId("100");
        when(mapper.selectById(1L)).thenReturn(attachment);
        when(bizMapper.selectOne(any())).thenReturn(mapping);
        FileStorageService storage = mock(FileStorageService.class);
        when(storageFactory.getService("S3")).thenReturn(storage);
        when(storage.createAuthorizedDownloadUrl("biz/private.pdf")).thenReturn("https://signed.example/file");

        assertEquals("https://signed.example/file", service.createDownloadAccess(1L, null).getDirectUrl());
        verify(policy).requireAllowed("100", BusinessResourceAction.READ);
    }

    @Test
    void activeAttachmentWithoutBusinessMappingIsDenied() {
        when(mapper.selectById(1L)).thenReturn(attachment(false, 10L));
        when(bizMapper.selectOne(any())).thenReturn(null);

        assertThrows(BizException.class, () -> service.requireDownloadableAttachment(1L, null));
    }

    @Test
    void previewRejectsUnsupportedMimeTypeAfterAuthorization() {
        AttachmentEntity attachment = attachment(false, 10L);
        attachment.setMimeType("application/zip");
        BizAttachmentEntity mapping = new BizAttachmentEntity();
        mapping.setBizType(RESOURCE_TYPE);
        mapping.setBizId("100");
        when(mapper.selectById(1L)).thenReturn(attachment);
        when(bizMapper.selectOne(any())).thenReturn(mapping);

        assertThrows(BizException.class, () -> service.requirePreviewableAttachment(1L, null));
        verify(policy).requireAllowed("100", BusinessResourceAction.READ);
    }

    @Test
    void aggregateAttachmentMustBeActiveAndBelongToRequestedResource() {
        AttachmentEntity attachment = attachment(false, 10L);
        BizAttachmentEntity mapping = new BizAttachmentEntity();
        mapping.setBizType(RESOURCE_TYPE);
        mapping.setBizId("100");
        mapping.setAttachmentId(1L);
        when(mapper.selectById(1L)).thenReturn(attachment);
        when(bizMapper.selectOne(any())).thenReturn(mapping);

        assertSame(attachment, service.requireAggregateAttachment(1L, RESOURCE_TYPE, "100"));
    }

    @Test
    void temporaryAttachmentCannotBeExposedAsAggregateResource() {
        when(mapper.selectById(1L)).thenReturn(attachment(true, 10L));

        assertThrows(
                BizException.class,
                () -> service.requireAggregateAttachment(1L, RESOURCE_TYPE, "100"));
    }

    @Test
    void mismatchedAggregateAttachmentIsDenied() {
        when(mapper.selectById(1L)).thenReturn(attachment(false, 10L));
        when(bizMapper.selectOne(any())).thenReturn(null);

        assertThrows(
                BizException.class,
                () -> service.requireAggregateAttachment(1L, RESOURCE_TYPE, "100"));
    }

    @Test
    void deletedAttachmentCannotBeExposedAsAggregateResource() {
        AttachmentEntity attachment = attachment(false, 10L);
        attachment.setStatus("DELETED");
        when(mapper.selectById(1L)).thenReturn(attachment);

        assertThrows(
                BizException.class,
                () -> service.requireAggregateAttachment(1L, RESOURCE_TYPE, "100"));
    }

    @Test
    void aggregateWriteContractsRejectCallsWithoutCallerTransaction() {
        AttachmentPromoteCommand command = new AttachmentPromoteCommand();

        assertThrows(IllegalStateException.class, () -> service.promoteForAggregate(command));
        assertThrows(IllegalStateException.class,
                () -> service.deleteForAggregate(RESOURCE_TYPE, "100"));

        verifyNoInteractions(txService);
    }

    @Test
    void aggregatePromoteParticipatesWhenCallerTransactionIsActive() throws IOException {
        AttachmentPromoteCommand command = new AttachmentPromoteCommand();
        command.setAttachmentIds(List.of());
        command.setBizType(RESOURCE_TYPE);
        command.setBizId("100");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.promoteForAggregate(command);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }

        verify(writer).promote(command);
    }

    private AttachmentEntity attachment(boolean temporary, Long creatorId) {
        AttachmentEntity attachment = new AttachmentEntity();
        attachment.setId(1L);
        attachment.setStatus(temporary ? "TEMP" : "ACTIVE");
        attachment.setCreateUser(creatorId);
        if (temporary) {
            attachment.setUploadSessionId("session");
            attachment.setExpiresAt(java.time.LocalDateTime.now().plusHours(1));
        }
        return attachment;
    }

    private BusinessResourceRegistration registration() {
        return new BusinessResourceRegistration() {
            @Override
            public String resourceType() {
                return RESOURCE_TYPE;
            }

            @Override
            public BusinessResourceAccessPolicy accessPolicy() {
                return policy;
            }
        };
    }
}
