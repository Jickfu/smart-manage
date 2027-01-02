package sm.domain.sys.base.fileartifact.service;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import sm.domain.sys.base.fileartifact.contract.OutputAccess;
import sm.domain.sys.base.fileartifact.contract.PreparedFileArtifact;
import sm.domain.sys.base.fileartifact.mapper.FileArtifactMapper;
import sm.domain.sys.base.fileartifact.model.entity.FileArtifactEntity;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.storage.FileStoragePurpose;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;
import sm.system.storage.FileStoreResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FileArtifactServiceTests {
    @ParameterizedTest
    @ValueSource(ints = {TransactionSynchronization.STATUS_ROLLED_BACK, TransactionSynchronization.STATUS_COMMITTED, TransactionSynchronization.STATUS_UNKNOWN})
    void registeredExportIsDiscardedOnlyOnConfirmedOuterRollback(int completion) throws IOException {
        var operator = mock(CurrentOperatorProvider.class);
        var factory = mock(FileStorageServiceFactory.class);
        var storage = mock(FileStorageService.class);
        var service = new FileArtifactService(mock(FileArtifactMapper.class), mock(FileArtifactTxService.class), factory, operator);
        when(operator.getCurrentUserIdOrNull()).thenReturn(1L);
        when(factory.getService()).thenReturn(storage);
        String path = "export/test.xlsx";
        when(storage.store(any(), any(), any(), anyLong(), any())).thenReturn(FileStoreResult.of("test.xlsx", path, 1, () -> {
        }, () -> storage.delete(path)));

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.create(FileStoragePurpose.DATA_EXPORT_RESULT, "test.xlsx", "application/octet-stream", new byte[1], Duration.ofDays(1), null);
            verify(storage, never()).delete(path);
            TransactionSynchronizationUtils.triggerAfterCompletion(completion);
            verify(storage, times(completion == TransactionSynchronization.STATUS_ROLLED_BACK ? 1 : 0)).delete(path);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void cleanupAdvancesPastFailedObjectIntoNextBatch() {
        var mapper = mock(FileArtifactMapper.class);
        var storage = mock(FileStorageServiceFactory.class);
        var cleanup = new FileArtifactService(mapper, new FileArtifactTxService(mapper, new FileArtifactWriter(mapper)), storage, mock(CurrentOperatorProvider.class));
        var artifacts = LongStream.rangeClosed(1, 201).mapToObj(id -> {
            var artifact = expiredArtifact();
            artifact.setId(id);
            artifact.setObjectKey("export/" + id);
            return artifact;
        }).toList();
        when(mapper.selectCleanupBatch(any(), any(), any(), any(), anyInt()))
                .thenReturn(artifacts.subList(0, 200))
                .thenAnswer(invocation -> {
                    assertThat(invocation.<Long>getArgument(3)).isEqualTo(200L);
                    return List.of(artifacts.getLast());
                });
        when(mapper.updateById(any(FileArtifactEntity.class))).thenReturn(1);
        when(storage.getService("LOCAL")).thenThrow(new IllegalStateException("模拟首次删除失败")).thenReturn(mock(FileStorageService.class));

        assertThat(cleanup.cleanupExpiredAndPending()).isOne();
        assertThat(artifacts.getFirst().getStatus()).isEqualTo("PENDING_DELETE");
        assertThat(artifacts.subList(1, artifacts.size())).allMatch(item -> "DELETED".equals(item.getStatus()));
    }

    @Test
    void cleanupSkipsPhysicalObjectWhenDownloadWinsVersionRace() {
        var mapper = mock(FileArtifactMapper.class);
        var storage = mock(FileStorageServiceFactory.class);
        var service = new FileArtifactService(mapper, new FileArtifactTxService(mapper, new FileArtifactWriter(mapper)), storage, mock(CurrentOperatorProvider.class));
        var candidate = expiredArtifact();
        when(mapper.selectCleanupBatch(any(), any(), any(), any(), anyInt())).thenReturn(List.of(candidate));
        when(mapper.updateById(candidate)).thenReturn(0);

        assertThat(service.cleanupExpiredAndPending()).isZero();
        verify(mapper).updateById(candidate);
        verifyNoInteractions(storage);
    }

    @Test
    void failedPhysicalDeleteLeavesExpiredArtifactPendingForRetry() throws Exception {
        var mapper = mock(FileArtifactMapper.class);
        var storage = mock(FileStorageServiceFactory.class);
        var files = mock(FileStorageService.class);
        var service = new FileArtifactService(mapper, new FileArtifactTxService(mapper, new FileArtifactWriter(mapper)), storage, mock(CurrentOperatorProvider.class));
        var candidate = expiredArtifact();
        when(mapper.selectCleanupBatch(any(), any(), any(), any(), anyInt())).thenReturn(List.of(candidate));
        when(mapper.updateById(candidate)).thenReturn(1);
        when(storage.getService("LOCAL")).thenReturn(files);
        doThrow(new IOException("存储暂不可用")).doNothing().when(files).delete(candidate.getObjectKey());

        assertThat(service.cleanupExpiredAndPending()).isOne();
        assertThat(candidate.getStatus()).isEqualTo("PENDING_DELETE");
        assertThat(service.cleanupExpiredAndPending()).isZero();
        assertThat(candidate.getStatus()).isEqualTo("DELETED");
    }

    @Test
    void deniedOutputClaimReleasesItsDownloadSlot() {
        var fixture = fixture(staleClaim(FileStoragePurpose.BUSINESS_OUTPUT));
        var policy = registerOutputPolicy(fixture.service());
        var claim = new FileArtifactDownloadClaim(fixture.staleClaim(), "claim-value");
        when(fixture.txService().claim(any(), any(), any())).thenReturn(claim);
        var denied = new IllegalStateException("当前组织无权访问");
        doThrow(denied).when(policy).authorize(1L);
        assertThatThrownBy(() -> fixture.service().claim(1L)).isSameAs(denied);
        verify(fixture.txService()).release(claim);
    }

    @Test
    void expiredOutputForgetsFiltersEvenWhenStorageFails() {
        var mapper = mock(FileArtifactMapper.class);
        var storage = mock(FileStorageServiceFactory.class);
        var service = new FileArtifactService(mapper, new FileArtifactTxService(mapper, new FileArtifactWriter(mapper)), storage, mock(CurrentOperatorProvider.class));
        var policy = registerOutputPolicy(service);
        var candidate = expiredArtifact();
        candidate.setId(7L);
        candidate.setPurpose(FileStoragePurpose.BUSINESS_OUTPUT.name());
        when(mapper.selectCleanupBatch(any(), any(), any(), any(), anyInt())).thenReturn(List.of(candidate));
        when(mapper.updateById(candidate)).thenReturn(0, 1);
        when(storage.getService("LOCAL")).thenThrow(new IllegalStateException("模拟存储故障"));

        // 下载声明先到时仍需保留复核条件，失效事务提交后才可清除。
        assertThat(service.cleanupExpiredAndPending()).isZero();
        verifyNoInteractions(policy);
        candidate.setStatus("ACTIVE");
        assertThat(service.cleanupExpiredAndPending()).isOne();
        verify(policy).discard(7L);
        assertThat(candidate.getStatus()).isEqualTo("PENDING_DELETE");
    }

    private OutputAccess registerOutputPolicy(FileArtifactService service) {
        var policy = mock(OutputAccess.class);
        var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        beans.addBean("policy", policy);
        service.outputAccess(beans.getBeanProvider(OutputAccess.class));
        return policy;
    }

    private FileArtifactEntity expiredArtifact() {
        var entity = new FileArtifactEntity();
        entity.setStatus("ACTIVE");
        entity.setStorageType("LOCAL");
        entity.setObjectKey("export/test.xlsx");
        entity.setVersion(1);
        entity.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        return entity;
    }

    @Test
    void releaseFailureDoesNotExposeClaimTokenInTransferError() {
        var fixture = fixture(staleClaim(FileStoragePurpose.ONE_TIME_CREDENTIAL));
        var claim = new FileArtifactDownloadClaim(fixture.staleClaim(), "claim-value");
        doThrow(new IllegalStateException(claim.claimToken())).when(fixture.txService()).release(claim);
        var transfer = new IOException("传输中断");
        fixture.service().releaseQuietly(claim, transfer);
        assertThat(transfer.getSuppressed()).singleElement().satisfies(error -> assertThat(error)
                .hasMessageContaining("IllegalStateException").hasMessageNotContaining(claim.claimToken()).hasNoCause());
    }

    @Test
    void staleOneTimeCredentialClaimMustBeInvalidatedInsteadOfReopened() {
        Fixture fixture = fixture(staleClaim(FileStoragePurpose.ONE_TIME_CREDENTIAL));

        assertThat(fixture.service().cleanupExpiredAndPending()).isZero();

        verify(fixture.txService()).invalidateStaleClaim(fixture.staleClaim());
        verify(fixture.txService(), never()).releaseStaleClaim(fixture.staleClaim());
    }

    @Test
    void staleOrdinaryArtifactClaimMayBeReopened() {
        Fixture fixture = fixture(staleClaim(FileStoragePurpose.DATA_EXPORT_RESULT));

        assertThat(fixture.service().cleanupExpiredAndPending()).isZero();

        verify(fixture.txService()).releaseStaleClaim(fixture.staleClaim());
        verify(fixture.txService(), never()).invalidateStaleClaim(fixture.staleClaim());
    }

    @Test
    void storageDetailsStayOutOfBusinessMessagesAndCompensationErrors() throws Exception {
        var factory = mock(FileStorageServiceFactory.class);
        var storage = mock(FileStorageService.class);
        var operator = mock(CurrentOperatorProvider.class);
        var service = new FileArtifactService(mock(FileArtifactMapper.class), mock(FileArtifactTxService.class), factory, operator);
        when(operator.getCurrentUserIdOrNull()).thenReturn(1L);
        when(factory.getService()).thenReturn(storage);
        String path = "/private-directory/export.xlsx";
        when(storage.store(any(), any(), any(), anyLong(), any())).thenThrow(new IOException(path));
        assertThatThrownBy(() -> service.prepare(FileStoragePurpose.DATA_EXPORT_RESULT, "export.xlsx",
                "application/octet-stream", new byte[1], Duration.ofDays(1), null))
                .isInstanceOf(BizException.class).hasMessageNotContaining(path);

        var stored = mock(FileStoreResult.class);
        when(stored.getStoredPath()).thenReturn(path);
        doThrow(new IOException(path)).when(stored).discard();
        var failure = new IllegalStateException("登记失败");
        service.discardQuietly(new PreparedFileArtifact(FileStoragePurpose.DATA_EXPORT_RESULT, 1L,
                "export.xlsx", "FTP", stored, "application/octet-stream", LocalDateTime.now(), null), failure);
        assertThat(failure.getSuppressed()).singleElement().satisfies(error -> assertThat(error).hasMessageContaining("keyHash=").hasMessageNotContaining(path).hasNoCause());
    }

    private Fixture fixture(FileArtifactEntity staleClaim) {
        FileArtifactMapper mapper = mock(FileArtifactMapper.class);
        FileArtifactTxService txService = mock(FileArtifactTxService.class);
        when(mapper.selectCleanupBatch(any(), any(), any(), any(), anyInt())).thenReturn(List.of(staleClaim));
        FileArtifactService service = new FileArtifactService(mapper, txService,
                mock(FileStorageServiceFactory.class), mock(CurrentOperatorProvider.class));
        return new Fixture(service, txService, staleClaim);
    }

    private FileArtifactEntity staleClaim(FileStoragePurpose purpose) {
        FileArtifactEntity entity = new FileArtifactEntity();
        entity.setId(1L);
        entity.setPurpose(purpose.name());
        entity.setStatus("DOWNLOADING");
        return entity;
    }

    private record Fixture(FileArtifactService service, FileArtifactTxService txService,
            FileArtifactEntity staleClaim) {
    }
}
