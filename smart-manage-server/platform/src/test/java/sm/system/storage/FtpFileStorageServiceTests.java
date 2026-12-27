package sm.system.storage;

import java.io.IOException;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FtpFileStorageServiceTests {

    private final FileStorageConfigProvider configProvider = mock(FileStorageConfigProvider.class);
    private final FTPClient ftpClient = mock(FTPClient.class);
    private final FtpFileStorageService storage = new TestFtpFileStorageService(configProvider, ftpClient);

    @Test
    void interruptedUploadRemovesPartialRemoteObjectUsingOriginalLocation() throws IOException {
        prepareConnectedClient();
        when(configProvider.uploadConfig("FTP")).thenReturn(config());
        when(configProvider.getFileStorageConfig()).thenThrow(new IllegalStateException("不得重新读取当前配置"));
        when(ftpClient.changeWorkingDirectory("asset/sys")).thenReturn(true);
        when(ftpClient.storeFile(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IOException("网络中断"));
        when(ftpClient.deleteFile(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        var failure = assertThrows(IOException.class,
                () -> storage.store("asset/sys", "test.TXT", "text/plain", 1, new java.io.ByteArrayInputStream(new byte[1])));
        assertEquals("网络中断", failure.getMessage());
        var name = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(ftpClient).storeFile(name.capture(), org.mockito.ArgumentMatchers.any());
        verify(ftpClient).deleteFile("asset/sys/" + name.getValue());
    }

    @Test
    void uploadCompensationUsesOriginalLocationEvenAfterSwitch() throws IOException {
        prepareConnectedClient();
        var original = config();
        when(configProvider.uploadConfig("FTP")).thenReturn(original);
        when(ftpClient.storeFile(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        var stored = storage.store("", "original.txt", "text/plain", 1, new java.io.ByteArrayInputStream(new byte[1]));
        when(configProvider.getFileStorageConfig()).thenThrow(new IllegalStateException("不得重新读取当前配置"));
        when(ftpClient.deleteFile(stored.getStoredPath())).thenReturn(true);

        stored.lockUploadLocation();
        stored.discard();

        verify(configProvider).lockUploadLocation(original);
        verify(ftpClient, org.mockito.Mockito.times(2)).connect("localhost", 21);
        verify(ftpClient).deleteFile(stored.getStoredPath());
    }

    @Test
    void loginFailureIsReportedAsStorageFailure() throws IOException {
        when(configProvider.getFileStorageConfig()).thenReturn(config());
        when(ftpClient.login("user", "password")).thenReturn(false);
        when(ftpClient.isConnected()).thenReturn(true);

        IOException exception = assertThrows(IOException.class, () -> storage.delete("temp/file.txt"));

        assertEquals("FTP 登录失败", exception.getMessage());
        verify(ftpClient).disconnect();
    }

    @Test
    void deleteFailureIsNotSilentlyIgnored() throws IOException {
        prepareConnectedClient();
        when(ftpClient.deleteFile("sys/file.txt")).thenReturn(false);
        when(ftpClient.listFiles("sys/file.txt")).thenReturn(new FTPFile[0]);
        when(ftpClient.getReplyCode()).thenReturn(550);

        assertThrows(IOException.class, () -> storage.delete("sys/file.txt"));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void missingFileIsAcceptedForIdempotentCleanupRetry(CapturedOutput output) throws IOException {
        prepareConnectedClient();
        when(ftpClient.deleteFile("sys/file.txt")).thenReturn(false);
        when(ftpClient.listFiles("sys/file.txt")).thenReturn(new FTPFile[0]);
        when(ftpClient.getReplyCode()).thenReturn(226);

        storage.delete("sys/file.txt");

        verify(ftpClient).listFiles("sys/file.txt");
        assertThat(output.getAll()).doesNotContain("sys/file.txt");
    }

    @Test
    void testAndUploadUseTheAbsoluteDirectoryWithoutCreatingRelativeDirectories() throws IOException {
        prepareConnectedClient();
        FileStorageConfig draft = new FileStorageConfig("FTP", null, "localhost", 2121, "user", "password", "/incoming",
                true, null, null, null, null, null, null);
        when(ftpClient.changeWorkingDirectory("/incoming")).thenReturn(true);
        when(configProvider.uploadConfig("FTP")).thenReturn(draft);
        when(ftpClient.storeFile(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        storage.checkConnection(draft);
        var result = storage.store("", "sample.TXT", "text/plain", 1, new java.io.ByteArrayInputStream(new byte[1]));
        assertThat(result.getStoredPath()).endsWith(".txt");
        verify(ftpClient, org.mockito.Mockito.times(2)).changeWorkingDirectory("/incoming");
        verify(ftpClient, org.mockito.Mockito.never()).makeDirectory(org.mockito.ArgumentMatchers.anyString());
        verify(ftpClient, org.mockito.Mockito.times(2)).setConnectTimeout(5000);
        verify(ftpClient, org.mockito.Mockito.times(2)).setDefaultTimeout(10000);
        verify(ftpClient, org.mockito.Mockito.times(2)).setDataTimeout(java.time.Duration.ofSeconds(30));
    }

    @Test
    void cannotCreateMissingDirectoryDuringCheckAndClosesEvenIfLogoutFails() throws IOException {
        prepareConnectedClient();
        var draft = new FileStorageConfig("FTP", null, "localhost", 21, "user", "password", "/missing",
                false, null, null, null, null, null, null);
        when(ftpClient.isConnected()).thenReturn(true);
        when(ftpClient.logout()).thenThrow(new IOException());
        assertThrows(IOException.class, () -> storage.checkConnection(draft));
        verify(ftpClient, org.mockito.Mockito.never()).makeDirectory(org.mockito.ArgumentMatchers.anyString());
        verify(ftpClient).disconnect();
    }

    private void prepareConnectedClient() throws IOException {
        when(configProvider.getFileStorageConfig()).thenReturn(config());
        when(ftpClient.login("user", "password")).thenReturn(true);
        when(ftpClient.setFileType(FTP.BINARY_FILE_TYPE)).thenReturn(true);
    }

    private FileStorageConfig config() {
        return new FileStorageConfig("FTP", null, "localhost", 21, "user", "password", null, false,
                null, null, null, null, null, null);
    }

    private static class TestFtpFileStorageService extends FtpFileStorageService {

        private final FTPClient ftpClient;

        private TestFtpFileStorageService(FileStorageConfigProvider configProvider, FTPClient ftpClient) {
            super(configProvider);
            this.ftpClient = ftpClient;
        }

        @Override
        protected FTPClient createClient() {
            return ftpClient;
        }
    }
}
