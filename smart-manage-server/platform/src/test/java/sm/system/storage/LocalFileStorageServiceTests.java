package sm.system.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.multipart.MultipartFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalFileStorageServiceTests {
    private final FileStorageConfigProvider provider = mock(FileStorageConfigProvider.class);
    private final FileStorageConfig original = mock(FileStorageConfig.class);
    private final LocalFileStorageService storage = new LocalFileStorageService(provider);
    @TempDir
    private Path directory;

    @BeforeEach
    void prepare() {
        when(original.localDir()).thenReturn(directory.resolve("root").toString());
        when(provider.uploadConfig("LOCAL")).thenReturn(original);
        when(provider.getFileStorageConfig()).thenReturn(original);
    }

    @Test
    void compensationUsesOriginalLocationEvenAfterConfigurationSwitch() throws IOException {
        var stored = storage.store("asset/sys", "sample.TXT", "text/plain", 1, new ByteArrayInputStream(new byte[1]));
        var next = mock(FileStorageConfig.class);
        when(next.localDir()).thenReturn(directory.resolve("next").toString());
        when(provider.getFileStorageConfig()).thenReturn(next);
        Path other = directory.resolve("next").resolve(stored.getStoredPath());
        Files.createDirectories(other.getParent());
        Files.writeString(other, "保留");
        stored.lockUploadLocation();
        stored.discard();
        stored.discard();
        verify(provider).lockUploadLocation(original);
        assertThat(directory.resolve("root").resolve(stored.getStoredPath())).doesNotExist();
        assertThat(other).hasContent("保留");
    }

    @Test
    void invalidKeysCannotReadOrDeleteOutsideTheConfiguredRoot() throws IOException {
        Files.createDirectories(directory.resolve("root"));
        Path outside = Files.writeString(directory.resolve("other.txt"), "保留");
        for (String key : java.util.List.of(outside.toString(), "../other.txt", "..\\other.txt")) {
            assertThrows(IOException.class, () -> storage.openStream(key));
            assertThrows(IOException.class, () -> storage.delete(key));
        }
        assertThat(outside).hasContent("保留");
        assertThrows(IOException.class, () -> storage.store("../other", "sample.txt", "text/plain", 1, new ByteArrayInputStream(new byte[1])));
        assertThat(directory.resolve("other")).doesNotExist();
    }

    @Test
    void readFailureLengthMismatchAndSourceCloseFailureLeaveNoObject() throws IOException {
        var broken = new InputStream() {
            private boolean first = true;
            @Override
            public int read() throws IOException {
                if (first) {
                    first = false;
                    return 1;
                }
                throw new IOException("读取中断");
            }
        };
        assertThrows(IOException.class, () -> storage.store("asset", "test.txt", "text/plain", 2, broken));
        assertThrows(IOException.class, () -> storage.store("asset", "test.txt", "text/plain", 2, new ByteArrayInputStream(new byte[1])));
        var file = mock(MultipartFile.class);
        when(file.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[1]) {
            @Override
            public void close() throws IOException {
                throw new IOException("源流关闭失败");
            }
        });
        when(file.getSize()).thenReturn(1L);
        when(file.getOriginalFilename()).thenReturn("test.txt");
        assertThrows(IOException.class, () -> storage.store("asset", file));
        assertThat(directory.resolve("root/asset")).isEmptyDirectory();
    }
}
