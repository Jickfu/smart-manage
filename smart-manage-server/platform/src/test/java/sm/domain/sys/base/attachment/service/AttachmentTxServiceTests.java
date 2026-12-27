package sm.domain.sys.base.attachment.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.model.entity.BizAttachmentEntity;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.ResultEnum;
import sm.system.storage.FileStoreResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AttachmentTxServiceTests {

    private final AttachmentMapper mapper = mock(AttachmentMapper.class);
    private final BizAttachmentMapper bizMapper = mock(BizAttachmentMapper.class);
    private final BusinessResourceRegistry registry = mock(BusinessResourceRegistry.class);
    private final AttachmentTxService txService = new AttachmentTxService(mapper, bizMapper, new AttachmentWriter(mapper, bizMapper), registry);

    @Test
    void removeSelectionOnlyAfterAuthorizedActiveAttachmentChangesState() {
        var binding = new BizAttachmentEntity();
        binding.setBizType("demo.office.leave");
        binding.setBizId("25");
        var file = new AttachmentEntity();
        file.setId(12L);
        file.setStatus("ACTIVE");
        when(bizMapper.selectOne(any())).thenReturn(binding);
        when(mapper.selectForUpdate(12L)).thenReturn(file);
        when(mapper.updateById(file)).thenReturn(1);

        txService.markPendingDelete(12L, "ACTIVE");

        var calls = inOrder(registry, mapper);
        calls.verify(registry).requireAttachmentAllowed("demo.office.leave", "25", 12L, BusinessResourceAction.DELETE);
        calls.verify(mapper).selectForUpdate(12L);
        calls.verify(mapper).updateById(file);
        calls.verify(registry).removeAttachmentSelection("demo.office.leave", "25", 12L);
        assertThrows(BizException.class, () -> txService.markPendingDelete(12L, "ACTIVE"));
        verify(registry).removeAttachmentSelection("demo.office.leave", "25", 12L);
    }

    @Test
    void changedStorageLocationRejectsTheUnregisteredUpload() {
        var stored = mock(FileStoreResult.class);
        org.mockito.Mockito.doThrow(new BizException(ResultEnum.DATA_CONFLICT)).when(stored).lockUploadLocation();

        assertThrows(BizException.class, () -> txService.persistUpload(
                "test.txt", stored, "text/plain", ".txt", "LOCAL", "sha256", "sys.base.ui-config", 24));

        org.mockito.Mockito.verifyNoInteractions(mapper, bizMapper);
    }

    @Test
    void persistUploadRejectsMetadataInsertFailure() {
        when(mapper.insert(any(AttachmentEntity.class))).thenReturn(0);

        assertThrows(BizException.class, () -> txService.persistUpload(
                "test.txt", mock(FileStoreResult.class), "text/plain", ".txt",
                "LOCAL", "sha256", "sys.base.ui-config", 24));
    }

    @Test
    void persistUploadRejectsTemporaryMappingFailure() {
        when(mapper.insert(any(AttachmentEntity.class))).thenReturn(1);
        when(bizMapper.insert(any(BizAttachmentEntity.class))).thenReturn(0);

        assertThrows(BizException.class, () -> txService.persistUpload(
                "test.txt", mock(FileStoreResult.class), "text/plain", ".txt",
                "LOCAL", "sha256", "sys.base.ui-config", 24));
    }

    @Test
    void promoteKeepsStableObjectKeyWhenDatabaseUpdateFails() {
        AttachmentEntity entity = new AttachmentEntity();
        entity.setId(1L);
        entity.setObjectKey("temp/stored.txt");
        entity.setStorageType("LOCAL");
        entity.setStatus("TEMP");
        entity.setExpiresAt(java.time.LocalDateTime.now().plusHours(1));
        AttachmentPromoteCommand form = new AttachmentPromoteCommand();
        form.setAttachmentIds(List.of(1L));
        form.setBizType("test-document");
        form.setBizId("100");
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        BizAttachmentEntity mapping = new BizAttachmentEntity();
        mapping.setBizType("test-document");
        when(bizMapper.selectOne(any())).thenReturn(mapping);
        when(mapper.updateById(entity)).thenReturn(0);

        assertThrows(BizException.class, () -> txService.promote(form));

        assertEquals("temp/stored.txt", entity.getObjectKey());
    }

    @ParameterizedTest
    @CsvSource({"DELETED,NOT_FOUND", "TEMP,PERMISSION_ERROR"})
    void promoteRejectsUnavailableOrUnmappedAttachment(String status, sm.system.response.ResultEnum reason) {
        AttachmentEntity entity = new AttachmentEntity();
        entity.setId(1L);
        entity.setStatus(status);
        entity.setExpiresAt(java.time.LocalDateTime.now().plusHours(1));
        AttachmentPromoteCommand form = new AttachmentPromoteCommand();
        form.setAttachmentIds(List.of(1L));
        form.setBizType("sys.base.ui-config");
        form.setBizId("100");
        when(mapper.selectForUpdate(1L)).thenReturn(entity);

        var error = assertThrows(BizException.class, () -> txService.promote(form));
        assertEquals(reason.getCode(), error.getCode());
        verify(mapper, never()).updateById(any(AttachmentEntity.class));
    }

    @Test
    void deleteOnlyMarksPendingAndReturnsStableStorageTarget() {
        AttachmentEntity entity = new AttachmentEntity();
        entity.setId(1L);
        entity.setObjectKey("sys/stored.txt");
        entity.setStorageType("LOCAL");
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);

        AttachmentDeletionTarget target = txService.markPendingDelete(1L);

        assertEquals("PENDING_DELETE", entity.getStatus());
        assertEquals("sys/stored.txt", target.objectKey());
        verify(mapper).updateById(entity);
    }

    @Test
    void temporaryWriteRechecksExpiryAfterWaitingForAttachmentLock() {
        var file = new AttachmentEntity();
        file.setId(1L);
        file.setStatus("TEMP");
        file.setExpiresAt(java.time.LocalDateTime.now().minusSeconds(1));
        when(mapper.selectForUpdate(1L)).thenReturn(file);
        var failure = assertThrows(BizException.class, () -> txService.markPendingDelete(1L, "TEMP"));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), failure.getCode());
        verify(mapper, never()).updateById(file);
        when(mapper.updateById(file)).thenReturn(1);
        assertEquals(1L, txService.markForCleanup(1L).attachmentId());
    }

    @Test
    void markDeletedRequiresPendingStateAndChecksUpdateResult() {
        AttachmentEntity entity = new AttachmentEntity();
        entity.setId(1L);
        entity.setStatus("PENDING_DELETE");
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);

        txService.markDeleted(1L);

        assertEquals("DELETED", entity.getStatus());
        verify(mapper).updateById(entity);
    }

    @Test
    void markDeletedAlwaysUsesIndependentTransaction() throws Exception {
        Transactional transactional = AttachmentTxService.class
                .getDeclaredMethod("markDeleted", Long.class)
                .getAnnotation(Transactional.class);

        assertEquals(Propagation.REQUIRES_NEW, transactional.propagation());
    }

    @Test
    void updateRemarkTrimsAndPersistsBusinessAttachmentRemark() {
        BizAttachmentEntity mapping = new BizAttachmentEntity();
        mapping.setId(2L);
        mapping.setAttachmentId(1L);
        AttachmentEntity attachment = new AttachmentEntity();
        attachment.setStatus("ACTIVE");
        when(mapper.selectForUpdate(1L)).thenReturn(attachment);
        when(bizMapper.selectById(2L)).thenReturn(mapping);
        when(bizMapper.updateById(mapping)).thenReturn(1);

        txService.updateRemark(2L, 1L, "  测试合同  ", "ACTIVE");

        assertEquals("测试合同", mapping.getRemark());
        verify(bizMapper).updateById(mapping);
    }

    @Test
    void updateRemarkRejectsMismatchedBusinessAttachment() {
        BizAttachmentEntity mapping = new BizAttachmentEntity();
        mapping.setId(2L);
        mapping.setAttachmentId(99L);
        AttachmentEntity attachment = new AttachmentEntity();
        attachment.setStatus("ACTIVE");
        when(mapper.selectForUpdate(1L)).thenReturn(attachment);
        when(bizMapper.selectById(2L)).thenReturn(mapping);

        assertThrows(BizException.class, () -> txService.updateRemark(2L, 1L, "备注", "ACTIVE"));

        verify(bizMapper, never()).updateById(mapping);
    }
}
