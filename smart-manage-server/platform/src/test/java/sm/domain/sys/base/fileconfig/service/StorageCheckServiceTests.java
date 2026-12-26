package sm.domain.sys.base.fileconfig.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import sm.domain.sys.base.fileconfig.model.form.FtpTestForm;
import sm.domain.sys.base.fileconfig.model.form.LocalTestForm;
import sm.domain.sys.base.fileconfig.model.form.S3TestForm;
import sm.system.exception.BizException;
import sm.system.storage.FileStorageConfig;
import sm.system.storage.FtpFileStorageService;
import sm.system.storage.S3FileStorageService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class StorageCheckServiceTests {
    private final FtpFileStorageService ftp = mock(FtpFileStorageService.class);
    private final S3FileStorageService s3 = mock(S3FileStorageService.class);
    private final StorageCheckService service = new StorageCheckService(ftp, s3);

    @Test
    void examinesDirectoriesWithoutCreatingAnything(@TempDir Path directory) throws IOException {
        var form = new LocalTestForm();
        form.setLocalDir(directory.toString());
        assertThat(service.testLocal(form)).contains("目录存在");
        form.setLocalDir(directory.resolve("missing/child").toString());
        assertThat(service.testLocal(form)).contains("尚未创建");
        assertThat(directory).isEmptyDirectory();
        form.setLocalDir(Files.createFile(directory.resolve("regular-file")).toString());
        assertThrows(BizException.class, () -> service.testLocal(form));
    }

    @Test
    void remoteChecksUseOnlyDraftCredentialsAndHideRawFailures() throws IOException {
        var form = new FtpTestForm();
        form.setFtpHost("example.invalid");
        form.setFtpUsername("tester");
        form.setFtpPassword(" test value ");
        form.setFtpPort(2121);
        service.testFtp(form);
        verify(ftp).checkConnection(new FileStorageConfig("FTP", null, "example.invalid", 2121, "tester",
                " test value ", null, null, null, null, null, null, null, null));
        var s3Form = new S3TestForm();
        s3Form.setS3Endpoint("https://example.invalid");
        s3Form.setS3Bucket("demo");
        s3Form.setS3Region("us-east-1");
        s3Form.setS3AccessKey("sample");
        s3Form.setS3SecretKey(" test value ");
        doThrow(new IllegalStateException("sensitive response")).when(s3).checkBucket(any());
        assertThat(assertThrows(BizException.class, () -> service.testS3(s3Form)).getMessage()).doesNotContain("sensitive response");
        verify(s3).checkBucket(new FileStorageConfig("S3", null, null, null, null, null, null, null,
                "https://example.invalid", "us-east-1", "demo", "sample", " test value ", true));
    }

    @Test
    void rejectsMalformedStorageLocationsBeforeConnecting() {
        for (String invalid : java.util.List.of("missing-host", "ftp://example.invalid", "https://bad host",
                "https://example.invalid:70000", "https://example.invalid?value=1", "https://user@example.invalid")) {
            assertThrows(BizException.class, () -> StorageInput.s3Endpoint(invalid));
        }
        StorageInput.s3Endpoint("http://127.0.0.1:9000");
        assertThrows(BizException.class, () -> StorageInput.ftpDirectory("/data/../images"));
    }
}
