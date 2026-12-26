package sm.domain.sys.base.fileartifact.service;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileArtifactServiceTests {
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
        when(mapper.selectList(any())).thenReturn(List.of(), List.of(staleClaim));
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
