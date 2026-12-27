package sm.domain.sys.base.fileartifact.controller;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.fileartifact.model.entity.FileArtifactEntity;
import sm.domain.sys.base.fileartifact.service.FileArtifactDownloadClaim;
import sm.domain.sys.base.fileartifact.service.FileArtifactService;
import sm.system.form.IdForm;
import sm.system.storage.FileStoragePurpose;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileArtifactControllerTests {
    @Test
    void successfulTransferCompletesClaim() throws Exception {
        Fixture fixture = fixture();
        when(fixture.storage().openStream("credential.xlsx"))
                .thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));

        var response = fixture.controller().download(idForm());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        response.getBody().writeTo(new ByteArrayOutputStream());

        verify(fixture.service()).complete(fixture.claim());
    }

    @Test
    void openStreamFailureReleasesClaim() throws Exception {
        Fixture fixture = fixture();
        IOException failure = new IOException("storage unavailable");
        when(fixture.storage().openStream("credential.xlsx")).thenThrow(failure);

        assertThrows(IOException.class,
                () -> fixture.controller().download(idForm()).getBody().writeTo(new ByteArrayOutputStream()));

        verify(fixture.service()).releaseQuietly(fixture.claim(), failure);
    }

    @Test
    void transferFailureReleasesClaim() throws Exception {
        Fixture fixture = fixture();
        IOException failure = new IOException("connection interrupted");
        InputStream failingStream = new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }
        };
        when(fixture.storage().openStream("credential.xlsx")).thenReturn(failingStream);

        assertThrows(IOException.class,
                () -> fixture.controller().download(idForm()).getBody().writeTo(new ByteArrayOutputStream()));

        verify(fixture.service()).releaseQuietly(fixture.claim(), failure);
    }

    @Test
    void uncertainLastWriteDoesNotReopenCredential() throws Exception {
        Fixture fixture = fixture();
        when(fixture.storage().openStream("credential.xlsx"))
                .thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        IOException failure = new IOException("response lost");
        var output = new java.io.FilterOutputStream(new ByteArrayOutputStream()) {
            @Override
            public void write(byte[] bytes, int offset, int length) throws IOException {
                super.write(bytes, offset, length);
                throw failure;
            }
        };

        assertThrows(IOException.class, () -> fixture.controller().download(idForm()).getBody().writeTo(output));
        verify(fixture.service(), never()).complete(fixture.claim());
        verify(fixture.service(), never()).releaseQuietly(fixture.claim(), failure);
    }

    @Test
    void shortReadReleasesOnlyTheIncompleteDownload() throws Exception {
        Fixture fixture = fixture();
        when(fixture.storage().openStream("credential.xlsx"))
                .thenReturn(new ByteArrayInputStream(new byte[]{1, 2}));
        var output = new ByteArrayOutputStream();

        IOException failure = assertThrows(java.io.EOFException.class,
                () -> fixture.controller().download(idForm()).getBody().writeTo(output));

        org.junit.jupiter.api.Assertions.assertEquals(2, output.size());
        verify(fixture.service()).releaseQuietly(fixture.claim(), failure);
        verify(fixture.service(), never()).complete(fixture.claim());
    }

    @Test
    void closeFailureAfterAllBytesDoesNotReopenClaim() throws Exception {
        Fixture fixture = fixture();
        IOException failure = new IOException("close failed");
        when(fixture.storage().openStream("credential.xlsx"))
                .thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}) {
                    @Override
                    public void close() throws IOException {
                        throw failure;
                    }
                });
        var output = new ByteArrayOutputStream();

        assertThrows(IOException.class, () -> fixture.controller().download(idForm()).getBody().writeTo(output));

        org.junit.jupiter.api.Assertions.assertEquals(3, output.size());
        verify(fixture.service()).complete(fixture.claim());
        verify(fixture.service(), never()).releaseQuietly(fixture.claim(), failure);
    }

    @Test
    void completeFailureMustNotReleaseTransferredOneTimeArtifact() throws Exception {
        Fixture fixture = fixture();
        RuntimeException failure = new RuntimeException("database unavailable");
        when(fixture.storage().openStream("credential.xlsx"))
                .thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        org.mockito.Mockito.doThrow(failure).when(fixture.service()).complete(fixture.claim());

        assertThrows(RuntimeException.class,
                () -> fixture.controller().download(idForm()).getBody().writeTo(new ByteArrayOutputStream()));

        verify(fixture.service()).complete(fixture.claim());
        verify(fixture.service(), never()).releaseQuietly(fixture.claim(), failure);
    }

    private Fixture fixture() {
        FileArtifactService service = mock(FileArtifactService.class);
        FileStorageServiceFactory storageFactory = mock(FileStorageServiceFactory.class);
        FileStorageService storage = mock(FileStorageService.class);
        FileArtifactEntity entity = new FileArtifactEntity();
        entity.setId(1L);
        entity.setStorageType("LOCAL");
        entity.setObjectKey("credential.xlsx");
        entity.setOriginalName("credential.xlsx");
        entity.setMimeType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        entity.setFileSize(3L);
        entity.setPurpose(FileStoragePurpose.ONE_TIME_CREDENTIAL.name());
        FileArtifactDownloadClaim claim = new FileArtifactDownloadClaim(entity, "claim-1");
        when(service.claim(1L)).thenReturn(claim);
        when(storageFactory.getService("LOCAL")).thenReturn(storage);
        return new Fixture(new FileArtifactController(service, storageFactory), service, storage, claim);
    }

    private IdForm idForm() {
        IdForm form = new IdForm();
        form.setId(1L);
        return form;
    }

    private record Fixture(FileArtifactController controller, FileArtifactService service,
            FileStorageService storage, FileArtifactDownloadClaim claim) {
    }
}
