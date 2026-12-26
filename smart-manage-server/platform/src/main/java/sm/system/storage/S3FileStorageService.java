package sm.system.storage;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.annotation.PreDestroy;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

/** AWS S3 与 MinIO 共用的私有对象存储实现。 */
@Component
public class S3FileStorageService implements FileStorageService {
    private final FileStorageConfigProvider configProvider;
    private CachedClients cachedClients;

    public S3FileStorageService(FileStorageConfigProvider configProvider) {
        this.configProvider = configProvider;
    }

    @Override
    public FileStoreResult store(String subDir, MultipartFile file) throws IOException {
        try (InputStream inputStream = file.getInputStream()) {
            return store(subDir, file.getOriginalFilename(), file.getContentType(), file.getSize(), inputStream);
        }
    }

    @Override
    public FileStoreResult store(String subDir, String originalName, String contentType,
            long fileSize, InputStream inputStream) throws IOException {
        FileStorageConfig config = configProvider.uploadConfig(getType());
        String objectKey = objectKey(subDir, originalName);
        try (S3Clients clients = acquireClients(config)) {
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(config.s3Bucket())
                    .key(objectKey)
                    .contentType(contentType)
                    .build();
            clients.client.putObject(request, RequestBody.fromInputStream(inputStream, fileSize));
            return FileStoreResult.of(objectKey.substring(objectKey.lastIndexOf('/') + 1), objectKey, fileSize,
                    () -> configProvider.lockUploadLocation(config), () -> {
                        // 补偿使用原配置的独立客户端，不替换正在使用的新配置客户端。
                        try (S3Client original = client(config)) {
                            original.deleteObject(DeleteObjectRequest.builder().bucket(config.s3Bucket()).key(objectKey).build());
                        }
                    });
        } catch (RuntimeException exception) {
            throw new IOException("S3 对象上传失败", exception);
        }
    }

    @Override
    public void delete(String storedPath) throws IOException {
        FileStorageConfig config = config();
        try (S3Clients clients = acquireClients(config)) {
            clients.client.deleteObject(DeleteObjectRequest.builder().bucket(config.s3Bucket()).key(storedPath).build());
        } catch (RuntimeException exception) {
            throw new IOException("S3 对象删除失败", exception);
        }
    }

    @Override
    public InputStream openStream(String storedPath) throws IOException {
        FileStorageConfig config = config();
        try (S3Clients clients = acquireClients(config)) {
            InputStream stream = clients.client.getObject(GetObjectRequest.builder()
                    .bucket(config.s3Bucket()).key(storedPath).build());
            // 下载在返回后才真正读取，流持有独立引用，直至调用方关闭。
            return new DownloadStream(stream, clients.retain());
        } catch (RuntimeException exception) {
            throw new IOException("S3 对象下载失败", exception);
        }
    }

    @Override
    public String createAuthorizedDownloadUrl(String storedPath) {
        FileStorageConfig config = config();
        GetObjectRequest objectRequest = GetObjectRequest.builder()
                .bucket(config.s3Bucket())
                .key(storedPath)
                .build();
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(1))
                .getObjectRequest(objectRequest)
                .build();
        try (S3Clients clients = acquireClients(config)) {
            return clients.presigner.presignGetObject(presignRequest).url().toString();
        }
    }

    @Override
    public String getType() {
        return "S3";
    }

    private FileStorageConfig config() {
        return configProvider.getFileStorageConfig();
    }

    private synchronized S3Clients acquireClients(FileStorageConfig config) {
        String fingerprint = configurationFingerprint(config);
        if (cachedClients != null && cachedClients.fingerprint().equals(fingerprint)) {
            return cachedClients.clients().retain();
        }
        S3Client client = client(config);
        S3Clients nextClients;
        try {
            nextClients = new S3Clients(client, presigner(config));
        } catch (RuntimeException failure) {
            client.close();
            throw failure;
        }
        CachedClients previousClients = cachedClients;
        cachedClients = new CachedClients(fingerprint, nextClients);
        if (previousClients != null) {
            previousClients.clients().close();
        }
        return nextClients.retain();
    }

    /** 配置变化时使用新客户端；摘要避免把存储凭据放入缓存键或诊断输出。 */
    private String configurationFingerprint(FileStorageConfig config) {
        String material = String.join("\u0000",
                value(config.s3Endpoint()), value(config.s3Region()), value(config.s3Bucket()),
                value(config.s3AccessKey()), value(config.s3SecretKey()), value(config.s3PathStyle()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("运行环境不支持 SHA-256", exception);
        }
    }

    private String value(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    @PreDestroy
    synchronized void closeClients() {
        if (cachedClients != null) {
            cachedClients.clients().close();
            cachedClients = null;
        }
    }

    /** 使用独立客户端检查草稿，避免替换线上连接或写入测试对象。 */
    public void checkBucket(FileStorageConfig draft) {
        try (S3Client probe = clientBuilder(draft)
                .overrideConfiguration(options -> options.apiCallTimeout(Duration.ofSeconds(10))
                        .apiCallAttemptTimeout(Duration.ofSeconds(8))
                        .retryStrategy(strategy -> strategy.maxAttempts(1)))
                .build()) {
            probe.headBucket(request -> request.bucket(draft.s3Bucket()));
        }
    }

    private S3Client client(FileStorageConfig config) {
        return clientBuilder(config).build();
    }

    private software.amazon.awssdk.services.s3.S3ClientBuilder clientBuilder(FileStorageConfig config) {
        return S3Client.builder()
                .endpointOverride(URI.create(config.s3Endpoint()))
                .region(Region.of(config.s3Region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(config.s3AccessKey(), config.s3SecretKey())))
                .forcePathStyle(Boolean.TRUE.equals(config.s3PathStyle()));
    }

    private S3Presigner presigner(FileStorageConfig config) {
        return S3Presigner.builder()
                .endpointOverride(URI.create(config.s3Endpoint()))
                .region(Region.of(config.s3Region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(config.s3AccessKey(), config.s3SecretKey())))
                .serviceConfiguration(software.amazon.awssdk.services.s3.S3Configuration.builder()
                        .pathStyleAccessEnabled(Boolean.TRUE.equals(config.s3PathStyle()))
                        .build())
                .build();
    }

    /** 缓存持有初始引用。轮换凭据仅释放缓存引用，在途请求都结束后才关闭连接池。 */
    private static final class S3Clients implements AutoCloseable {
        private final S3Client client;
        private final S3Presigner presigner;
        private final AtomicInteger references = new AtomicInteger(1);

        private S3Clients(S3Client client, S3Presigner presigner) {
            this.client = client;
            this.presigner = presigner;
        }

        private S3Clients retain() {
            references.incrementAndGet();
            return this;
        }

        @Override
        public void close() {
            if (references.decrementAndGet() == 0) {
                try {
                    client.close();
                } finally {
                    presigner.close();
                }
            }
        }
    }

    private static final class DownloadStream extends FilterInputStream {
        private final S3Clients clients;
        private boolean closed;

        private DownloadStream(InputStream stream, S3Clients clients) {
            super(stream);
            this.clients = clients;
        }

        @Override
        public synchronized void close() throws IOException {
            if (!closed) {
                closed = true;
                try (clients) {
                    super.close();
                }
            }
        }
    }

    private record CachedClients(String fingerprint, S3Clients clients) {
    }

    String objectKey(String subDir, String originalName) {
        String extension = FileStorageService.safeExtension(originalName);
        String uuid = UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT);
        LocalDate date = LocalDate.now();
        String normalizedDir = subDir == null ? "other" : subDir.replace('\\', '/').replaceAll("^/+|/+$", "");
        if (normalizedDir.contains("..")) {
            throw new IllegalArgumentException("对象键目录不允许包含相对路径片段");
        }
        return normalizedDir + "/" + date.getYear() + "/" + String.format("%02d", date.getMonthValue())
                + "/" + uuid.substring(0, 2) + "/" + uuid + extension;
    }
}
