package sm.domain.sys.openapi.management.service;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.system.openapi.OpenApiAssociatedData;
import sm.system.openapi.OpenApiEncryptedPayload;
import sm.system.openapi.OpenApiPayloadCipher;
import sm.system.openapi.OpenApiSignatureVerifier;

import static org.assertj.core.api.Assertions.assertThat;

/** 直接编译导出的客户端源码，保护签名和两种加密模式与真实服务端互通。 */
class OpenApiClientExampleTests {
    @TempDir
    static Path compilationDirectory;
    private static URLClassLoader sampleLoader;
    private static Class<?> sample;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeAll
    static void compileExportedSource() throws Exception {
        Path source = compilationDirectory.resolve("OpenApiClient.java");
        try (var input = OpenApiClientExampleTests.class.getResourceAsStream("/openapi/OpenApiClient.java")) {
            assertThat(input).isNotNull();
            Files.copy(input, source);
        }
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        int exitCode = ToolProvider.getSystemJavaCompiler().run(null, diagnostics, diagnostics,
                "-classpath", System.getProperty("java.class.path"), "-d", compilationDirectory.toString(), source.toString());
        assertThat(exitCode).withFailMessage(diagnostics.toString(StandardCharsets.UTF_8)).isZero();
        sampleLoader = new URLClassLoader(new java.net.URL[]{compilationDirectory.toUri().toURL()}, OpenApiClientExampleTests.class.getClassLoader());
        sample = sampleLoader.loadClass("OpenApiClient");
    }

    @AfterAll
    static void closeSampleLoader() throws Exception {
        if (sampleLoader != null) {
            sampleLoader.close();
        }
    }

    @Test
    void defaultDeploymentPrefixIsExcludedFromSignedPath() throws Exception {
        String publishedPath = "/openapi/sys/base/basic-data/v1/items/query";
        Object path = sample.getMethod("requestPath", URI.class, String.class)
                .invoke(null, URI.create("https://api.example.com/smart-manage-api" + publishedPath), publishedPath);
        assertThat(path).isEqualTo(publishedPath);
    }

    @Test
    @SuppressWarnings("unchecked")
    void generatedHeadersPassServerVerifierWithRawQueryAndRequestId() throws Exception {
        byte[] plaintext = "{\"categoryNumber\":\"分类\"}".getBytes(StandardCharsets.UTF_8);
        byte[] signingKey = new byte[32];
        String path = "/openapi/sys/base/basic-data/v1/items/query";
        String query = "?category=%E5%88%86%E7%B1%BB&order=2&order=1";
        Map<String, String> headers = (Map<String, String>) sample.getMethod("signatureHeaders",
                byte[].class, byte[].class, String.class, String.class, String.class, String.class,
                long.class, String.class, String.class)
                .invoke(null, plaintext, signingKey, "POST", path, query, "sm_example", 1700000000L,
                        "nonce_example", "request_example");
        new OpenApiSignatureVerifier().verify(plaintext, "POST", path, query, "application/json",
                "sm_example", 1700000000L, "nonce_example", "request_example",
                headers.get("Content-Digest"), headers.get("Signature-Input"), headers.get("Signature"), signingKey);
        assertThat(headers.get("Signature-Input")).contains("\"x-sm-request-id\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"AES-256-GCM", "SM4-GCM"})
    @SuppressWarnings("unchecked")
    void clientEncryptsRequestsAndDecryptsServerResponses(String algorithm) throws Exception {
        byte[] key = new byte["SM4-GCM".equals(algorithm) ? 16 : 32];
        byte[] request = "{\"categoryNumber\":\"demo\"}".getBytes(StandardCharsets.UTF_8);
        byte[] response = "{\"code\":0,\"msg\":\"\",\"data\":{},\"traceId\":null,\"feedbackLevel\":null}".getBytes(StandardCharsets.UTF_8);
        OpenApiPayloadCipher serverCipher = new OpenApiPayloadCipher();
        OpenApiAssociatedData requestAad = associatedData(algorithm, "request");
        byte[] clientRequestAad = clientAssociatedData(algorithm, "request");
        assertThat(clientRequestAad).isEqualTo(requestAad.bytes());
        Map<String, String> envelope = (Map<String, String>) sample.getMethod("encrypt",
                byte[].class, String.class, String.class, byte[].class, byte[].class)
                .invoke(null, request, algorithm, "sm_example", key, clientRequestAad);
        OpenApiEncryptedPayload payload = JSON.readValue(JSON.writeValueAsBytes(envelope), OpenApiEncryptedPayload.class);
        assertThat(serverCipher.decrypt(payload, key, requestAad)).isEqualTo(request);
        assertThat(Base64.getDecoder().decode(payload.iv())).hasSize(12);

        OpenApiAssociatedData responseAad = associatedData(algorithm, "response");
        OpenApiEncryptedPayload serverResponse = serverCipher.encrypt(response, algorithm, "sm_example", key, responseAad);
        JsonNode responseEnvelope = JSON.readTree(JSON.writeValueAsBytes(serverResponse));
        byte[] decrypted = (byte[]) sample.getMethod("decrypt", JsonNode.class,
                String.class, String.class, byte[].class, byte[].class)
                .invoke(null, responseEnvelope, algorithm, "sm_example", key, clientAssociatedData(algorithm, "response"));
        assertThat(decrypted).isEqualTo(response);
    }

    private static byte[] clientAssociatedData(String algorithm, String direction) throws Exception {
        return (byte[]) sample.getMethod("associatedData", String.class, String.class, String.class,
                String.class, String.class, String.class, long.class, String.class, String.class)
                .invoke(null, algorithm, "sm_example", direction, "POST", "/openapi/example", "?",
                        1700000000L, "nonce_example", "request_example");
    }

    private static OpenApiAssociatedData associatedData(String algorithm, String direction) {
        return new OpenApiAssociatedData("1", algorithm, "sm_example", direction, "POST",
                "/openapi/example", "?", 1700000000L, "nonce_example", "request_example");
    }
}
