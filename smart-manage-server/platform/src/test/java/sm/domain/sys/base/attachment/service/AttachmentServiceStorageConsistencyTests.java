package sm.domain.sys.base.attachment.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.web.multipart.MultipartFile;

import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.system.exception.BizException;
import sm.system.resource.AttachmentUploadPolicy;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.ResultEnum;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.storage.FileStorageConfig;
import sm.system.storage.FileStorageConfigProvider;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;
import sm.system.storage.FileStoreResult;
import sm.system.storage.LocalFileStorageService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class AttachmentServiceStorageConsistencyTests {
    private final AttachmentMapper mapper = mock(AttachmentMapper.class);
    private final FileStorageServiceFactory storageFactory = mock(FileStorageServiceFactory.class);
    private final FileStorageService storage = mock(FileStorageService.class);
    private final AttachmentTxService txService = mock(AttachmentTxService.class);
    private final BusinessResourceRegistry resourceRegistry = mock(BusinessResourceRegistry.class);
    private final AttachmentService service = new AttachmentService(
            mapper, mock(BizAttachmentMapper.class), storageFactory, txService, mock(AttachmentWriter.class), resourceRegistry,
            mock(CurrentOperatorProvider.class),
            new sm.domain.sys.base.user.service.UserReferenceService(mock(UserMapper.class)), mock(SessionCredentialGuard.class));

    @BeforeEach
    void setUp() {
        when(resourceRegistry.objectPrefix("sys.base.ui-config")).thenReturn("asset/sys/base/ui-config");
        when(resourceRegistry.validateUpload(anyString(), any(MultipartFile.class)))
                .thenReturn(new AttachmentUploadPolicy(1024, List.of("txt"), List.of("text/plain"), 24));
        when(storageFactory.getService()).thenReturn(storage);
        when(storage.getType()).thenReturn("LOCAL");
    }

    @Test
    void cleanupRejectsOuterTransactionBeforeAcquiringAnyLocks() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            var failure = assertThrows(BizException.class, service::cleanupExpiredAndPending);
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), failure.getCode());
            verifyNoInteractions(mapper, txService, storageFactory);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }

    @Test
    void localStorageDoesNotLogObjectPaths(@TempDir Path directory, CapturedOutput output) throws IOException {
        var config = mock(FileStorageConfig.class);
        when(config.localDir()).thenReturn(directory.toString());
        var provider = mock(FileStorageConfigProvider.class);
        when(provider.uploadConfig("LOCAL")).thenReturn(config);
        when(provider.getFileStorageConfig()).thenReturn(config);
        var local = new LocalFileStorageService(provider);
        String key = local.store("private-attachment", file("test.TXT", "test")).getStoredPath();
        assertThat(key).startsWith("private-attachment/").endsWith(".txt");
        assertThat(directory.resolve(key)).exists();
        try (var stream = local.openStream(key)) {
            assertThat(stream.readAllBytes()).isEqualTo("test".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        local.delete(key);
        assertThat(directory.resolve(key)).doesNotExist();
        assertThat(output.getAll()).doesNotContain(key);
    }

    @Test
    void registeredUploadIsDiscardedWhenOuterTransactionRollsBack() throws IOException {
        MultipartFile file = file("test.txt", "test");
        String path = "asset/sys/stored.txt";
        when(storage.store("asset/sys/base/ui-config", file)).thenReturn(FileStoreResult.of("stored.txt", path, 4, () -> {
        }, () -> storage.delete(path)));
        when(txService.persistUpload(anyString(), any(FileStoreResult.class), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyInt())).thenReturn(new AttachmentReference());

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.upload(file, "sys.base.ui-config");
            verify(storage, never()).delete(path);
            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            verify(storage).delete(path);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void transactionCommitFailureTriggersStoredObjectCompensation() throws IOException {
        MultipartFile file = file("test.txt", "test");
        when(storage.store("asset/sys/base/ui-config", file))
                .thenReturn(FileStoreResult.of("stored.txt", "asset/sys/stored.txt", 4, () -> {
                }, () -> storage.delete("asset/sys/stored.txt")));
        when(txService.persistUpload(anyString(), any(FileStoreResult.class), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyInt()))
                .thenThrow(new TransactionSystemException("commit failed"));

        assertThrows(TransactionSystemException.class,
                () -> service.upload(file, "sys.base.ui-config"));

        verify(resourceRegistry).validateUpload("sys.base.ui-config", file);
        verify(txService).persistUpload(anyString(), any(FileStoreResult.class), anyString(), anyString(),
                anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.eq(24));
        verify(storage).delete("asset/sys/stored.txt");
    }

    @Test
    void compensationFailureIsAttachedToPersistenceFailureForTracing(CapturedOutput output) throws IOException {
        MultipartFile file = file("test.txt", "test");
        when(storage.store("asset/sys/base/ui-config", file))
                .thenReturn(FileStoreResult.of("stored.txt", "asset/sys/stored.txt", 4, () -> {
                }, () -> storage.delete("asset/sys/stored.txt")));
        TransactionSystemException persistenceFailure = new TransactionSystemException("commit failed");
        when(txService.persistUpload(anyString(), any(FileStoreResult.class), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyInt())).thenThrow(persistenceFailure);
        org.mockito.Mockito.doThrow(new IOException("cleanup offline: asset/sys/stored.txt"))
                .when(storage).delete("asset/sys/stored.txt");

        TransactionSystemException thrown = assertThrows(TransactionSystemException.class,
                () -> service.upload(file, "sys.base.ui-config"));

        assertEquals(1, thrown.getSuppressed().length);
        assertThat(thrown.getSuppressed()[0].getMessage()).contains("keyHash=").doesNotContain("sys/stored.txt");
        assertRedactedKey(output);
    }

    @Test
    void hashFailureBeforeStorageDoesNotCreateObject() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn("broken.txt");
        when(file.getInputStream()).thenThrow(new IOException("read failed"));

        assertThrows(IOException.class, () -> service.upload(file, "sys.base.ui-config"));

        verify(storage, never()).store(anyString(), any(MultipartFile.class));
        verify(txService, never()).persistUpload(anyString(), any(FileStoreResult.class), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void deleteRunsStorageAndFinalStateAfterPendingTransactionReturns(CapturedOutput output) throws IOException {
        AttachmentDeletionTarget target = new AttachmentDeletionTarget(1L, "LOCAL", "sys/stored.txt");
        when(txService.markPendingDelete(1L)).thenReturn(target);
        when(storageFactory.getService("LOCAL")).thenReturn(storage);

        service.deleteForAggregate(1L);

        var order = inOrder(txService, storage);
        order.verify(txService).markPendingDelete(1L);
        order.verify(storage).delete("sys/stored.txt");
        order.verify(txService).markDeleted(1L);
        assertRedactedKey(output);
    }

    @Test
    void aggregateRollbackNeverDeletesStoredObject() throws IOException {
        AttachmentDeletionTarget target = new AttachmentDeletionTarget(1L, "LOCAL", "sys/stored.txt");
        when(txService.markPendingDelete(1L)).thenReturn(target);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.deleteForAggregate(1L);

            verify(storage, never()).delete(anyString());
            for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            }
            verify(storage, never()).delete(anyString());
            verify(txService, never()).markDeleted(1L);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void aggregateCommitDeletesStoredObjectAndConfirmsFinalState() throws IOException {
        AttachmentDeletionTarget target = new AttachmentDeletionTarget(1L, "LOCAL", "sys/stored.txt");
        when(txService.markPendingDelete(1L)).thenReturn(target);
        when(storageFactory.getService("LOCAL")).thenReturn(storage);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.deleteForAggregate(1L);

            verify(storage, never()).delete(anyString());
            for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCommit();
            }
            verify(storage).delete("sys/stored.txt");
            verify(txService).markDeleted(1L);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void storageDeleteFailureLeavesPendingStateForRetry(CapturedOutput output) throws IOException {
        AttachmentDeletionTarget target = new AttachmentDeletionTarget(1L, "LOCAL", "sys/stored.txt");
        when(txService.markPendingDelete(1L)).thenReturn(target);
        when(storageFactory.getService("LOCAL")).thenReturn(storage);
        org.mockito.Mockito.doThrow(new IOException("offline: sys/stored.txt")).when(storage).delete("sys/stored.txt");

        service.deleteForAggregate(1L);

        verify(txService, never()).markDeleted(1L);
        assertRedactedKey(output);
    }

    @Test
    void cleanupReportsFinalStateFailureSoPendingEntryWillBeRetried(CapturedOutput output) throws IOException {
        AttachmentEntity candidate = new AttachmentEntity();
        candidate.setId(1L);
        candidate.setStatus("PENDING_DELETE");
        candidate.setStorageType("LOCAL");
        candidate.setObjectKey("sys/stored.txt");
        when(mapper.selectCleanupBatch(any(), any(), anyInt())).thenReturn(List.of(candidate));
        when(txService.markForCleanup(1L))
                .thenReturn(new AttachmentDeletionTarget(1L, "LOCAL", "sys/stored.txt"));
        when(storageFactory.getService("LOCAL")).thenReturn(storage);
        org.mockito.Mockito.doThrow(new TransactionSystemException("status commit failed"))
                .when(txService).markDeleted(1L);

        assertEquals(1, service.cleanupExpiredAndPending());
        verify(storage).delete("sys/stored.txt");
        assertRedactedKey(output);
    }

    private void assertRedactedKey(CapturedOutput output) {
        assertThat(output.getAll()).containsPattern("keyHash=[0-9a-f]{16}").doesNotContain("sys/stored.txt");
    }

    private MultipartFile file(String originalName, String content) throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn(originalName);
        when(file.getContentType()).thenReturn("text/plain");
        when(file.getSize()).thenReturn((long) content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        when(file.getInputStream()).thenAnswer(ignored -> new ByteArrayInputStream(
                content.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return file;
    }
}
