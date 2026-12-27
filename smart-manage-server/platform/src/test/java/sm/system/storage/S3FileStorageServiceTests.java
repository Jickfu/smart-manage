package sm.system.storage;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Isolated("对象键测试会临时切换 JVM 的格式化区域")
class S3FileStorageServiceTests {
    private final FileStorageConfigProvider provider = mock(FileStorageConfigProvider.class);
    private final S3FileStorageService service = new S3FileStorageService(provider);

    @Test
    void credentialRotationKeepsThePreviousDownloadStreamOpen() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var finish = new CountDownLatch(1);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 4);
                var body = exchange.getResponseBody();
                body.write(1);
                body.flush();
                // 等到新凭据真正用于另一请求再发送剩余数据，避免客户端缓冲整个响应而漏检中断。
                if (finish.await(10, TimeUnit.SECONDS)) {
                    body.write(new byte[]{2, 3, 4});
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            when(provider.getFileStorageConfig()).thenReturn(localConfig(endpoint, "original"));
            try (var stream = service.openStream("demo/report")) {
                assertThat(stream.read()).isEqualTo(1);
                when(provider.getFileStorageConfig()).thenReturn(localConfig(endpoint, "replacement"));
                assertThat(service.createAuthorizedDownloadUrl("demo/other")).contains("replacement");
                finish.countDown();
                assertThat(stream.readAllBytes()).containsExactly(2, 3, 4);
            }
        } finally {
            finish.countDown();
            server.stop(0);
            service.closeClients();
        }
    }

    @Test
    void bucketCheckUsesHeadOnlyAndDoesNotReadTheActiveConfiguration() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new java.util.concurrent.CopyOnWriteArrayList<String>();
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
                exchange.sendResponseHeaders(200, -1);
            }
        });
        server.start();
        try {
            service.checkBucket(localConfig("http://127.0.0.1:" + server.getAddress().getPort(), "draft"));
            assertThat(calls).singleElement().asString().matches("HEAD /local-only/?");
            org.mockito.Mockito.verifyNoInteractions(provider);
        } finally {
            server.stop(0);
        }
    }

    private FileStorageConfig localConfig(String endpoint, String accessKey) {
        return new FileStorageConfig("S3", null, null, null, null, null, null, null,
                endpoint, "us-east-1", "local-only", accessKey, "local-fixture", true);
    }

    @Test
    void authorizedLinkForcesDownloadAndAvoidsCaching() {
        when(provider.getFileStorageConfig()).thenReturn(localConfig("http://127.0.0.1:8081", "local"));
        try {
            assertThat(service.createAuthorizedDownloadUrl("asset/example.pdf"))
                    .contains("response-content-disposition=attachment", "response-cache-control=no-store", "X-Amz-Expires=60");
        } finally {
            service.closeClients();
        }
    }

    @Test
    void objectKeyUsesRegisteredPrefixDateShardRandomNameAndSafeExtension() {
        String objectKey;
        var original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            // 多实例使用同一存储桶，日期分目录必须统一使用 ASCII 数字。
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
            objectKey = service.objectKey("asset/sys/base/ui-config", "../../Logo.PNG");
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }

        assertThat(objectKey).matches(
                "asset/sys/base/ui-config/\\d{4}/\\d{2}/[0-9a-f]{2}/[0-9a-f]{32}\\.png");
        assertThat(objectKey).doesNotContain("Logo", "..");
        assertThat(service.objectKey("asset/sys/base", "file.ABCDEFGHIJKLMNOP")).endsWith(".abcdefghijklmnop");
        assertThat(service.objectKey("asset/sys/base", "file.ABCDEFGHIJKLMNOPQ")).doesNotContain(".");
    }

    @Test
    void objectKeyRejectsRelativeDirectorySegments() {
        assertThrows(IllegalArgumentException.class,
                () -> service.objectKey("biz/sys/../secret", "report.pdf"));
    }
}
