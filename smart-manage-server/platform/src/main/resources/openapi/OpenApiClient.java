import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 调用方独立示例：凭据通过环境变量提供，原始业务数据不写入日志。 */
public class OpenApiClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getEncoder();
    private static final Base64.Decoder DECODER = Base64.getDecoder();

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 1) {
            throw new IllegalArgumentException("用法：OpenApiClient request.json");
        }
        URI uri = URI.create(environment("SM_OPENAPI_URL"));
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getFragment() != null
                || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("服务地址必须是无用户信息和片段的 HTTPS URL");
        }
        String keyId = environment("SM_OPENAPI_KEY_ID");
        String algorithm = switch (environment("SM_OPENAPI_MODE")) {
            case "NONE" -> "NONE";
            case "AES_256_GCM" -> "AES-256-GCM";
            case "SM4_GCM" -> "SM4-GCM";
            default -> throw new IllegalArgumentException("不支持的报文模式");
        };
        byte[] signingKey = decodeKey(environment("SM_OPENAPI_SIGNING_KEY"), 32);
        int encryptionKeyLength = "SM4-GCM".equals(algorithm) ? 16 : 32;
        byte[] requestKey = "NONE".equals(algorithm) ? null
                : decodeKey(environment("SM_OPENAPI_REQUEST_KEY"), encryptionKeyLength);
        byte[] responseKey = "NONE".equals(algorithm) ? null
                : decodeKey(environment("SM_OPENAPI_RESPONSE_KEY"), encryptionKeyLength);
        byte[] businessBody = Files.readAllBytes(Path.of(arguments[0]));
        if (!JSON.readTree(businessBody).isObject()) {
            throw new IllegalArgumentException("业务请求必须是 JSON 对象");
        }
        String method = "POST";
        String path = requestPath(uri, environment("SM_OPENAPI_PATH"));
        String query = uri.getRawQuery() == null ? "?" : "?" + uri.getRawQuery();
        long created = Instant.now().getEpochSecond();
        String nonce = UUID.randomUUID().toString();
        String requestId = UUID.randomUUID().toString();
        byte[] wireBody = businessBody;
        if (!"NONE".equals(algorithm)) {
            wireBody = JSON.writeValueAsBytes(encrypt(businessBody, algorithm, keyId, requestKey,
                    associatedData(algorithm, keyId, "request", method, path, query, created, nonce, requestId)));
        }
        Map<String, String> headers = signatureHeaders(wireBody, signingKey,
                method, path, query, keyId, created, nonce, requestId);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
                .method(method, HttpRequest.BodyPublishers.ofByteArray(wireBody));
        headers.forEach(builder::header);
        // 禁止自动跟随重定向，避免签名路径变化和凭据相关头被转发。
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("HTTP 调用失败：" + response.statusCode() + "，Request ID=" + requestId);
            }
            JsonNode result = JSON.readTree(response.body());
            requireSuccess(result, requestId);
            if (!"NONE".equals(algorithm)) {
                byte[] plaintext = decrypt(result.get("data"), algorithm, keyId, responseKey,
                        associatedData(algorithm, keyId, "response", method, path, query, created, nonce, requestId));
                result = JSON.readTree(plaintext);
                requireSuccess(result, requestId);
            }
            // 在这里消费 result.get("data")；不要把业务数据或密钥直接写入日志。
            System.out.println("调用成功，Request ID=" + requestId);
        }
    }

    public static String requestPath(URI uri, String publishedPath) {
        // 服务端在验签和 AAD 中使用目录路径，默认部署前缀 /smart-manage-api 不属于该路径。
        if (!publishedPath.startsWith("/openapi/") || publishedPath.contains("?")
                || publishedPath.contains("#") || !uri.getRawPath().endsWith(publishedPath)) {
            throw new IllegalArgumentException("完整 URL 与 API 目录路径不匹配");
        }
        return publishedPath;
    }

    public static Map<String, String> signatureHeaders(byte[] rawBody, byte[] signingKey,
            String method, String path, String query, String keyId, long created,
            String nonce, String requestId) throws Exception {
        String digest = "sha-256=:" + ENCODER.encodeToString(MessageDigest.getInstance("SHA-256").digest(rawBody)) + ":";
        Map<String, String> components = new LinkedHashMap<>();
        components.put("@method", method);
        components.put("@path", path);
        components.put("@query", query);
        components.put("content-type", "application/json");
        components.put("content-digest", digest);
        components.put("x-sm-key-id", keyId);
        components.put("x-sm-timestamp", Long.toString(created));
        components.put("x-sm-nonce", nonce);
        components.put("x-sm-request-id", requestId);
        String covered = String.join(" ", components.keySet().stream().map(name -> "\"" + name + "\"").toList());
        String parameters = "(" + covered + ");created=" + created + ";keyid=\"" + keyId
                + "\";nonce=\"" + nonce + "\";alg=\"hmac-sha256\"";
        StringBuilder signatureBase = new StringBuilder();
        components.forEach((name, value) -> signatureBase.append('"').append(name).append("\": ").append(value).append('\n'));
        signatureBase.append("\"@signature-params\": ").append(parameters);
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Content-Digest", digest);
        headers.put("X-Sm-Key-Id", keyId);
        headers.put("X-Sm-Timestamp", Long.toString(created));
        headers.put("X-Sm-Nonce", nonce);
        headers.put("X-Sm-Request-Id", requestId);
        headers.put("Signature-Input", "sm1=" + parameters);
        headers.put("Signature", "sm1=:" + ENCODER.encodeToString(hmac.doFinal(signatureBase.toString().getBytes(StandardCharsets.UTF_8))) + ":");
        return headers;
    }

    public static byte[] associatedData(String algorithm, String keyId, String direction,
            String method, String path, String query, long created, String nonce, String requestId) {
        return ("version=1\nalgorithm=" + algorithm + "\nkeyId=" + keyId + "\ndirection=" + direction
                + "\nmethod=" + method + "\npath=" + path + "\nquery=" + query + "\ncreated=" + created
                + "\nnonce=" + nonce + "\nrequestId=" + requestId).getBytes(StandardCharsets.UTF_8);
    }

    public static Map<String, String> encrypt(byte[] plaintext, String algorithm, String keyId,
            byte[] key, byte[] associatedData) throws Exception {
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        Cipher cipher = cipher(algorithm);
        cipher.init(Cipher.ENCRYPT_MODE, keySpec(algorithm, key), new GCMParameterSpec(128, iv));
        cipher.updateAAD(associatedData);
        byte[] combined = cipher.doFinal(plaintext);
        return Map.of("version", "1", "algorithm", algorithm, "keyId", keyId,
                "iv", ENCODER.encodeToString(iv),
                "ciphertext", ENCODER.encodeToString(Arrays.copyOf(combined, combined.length - 16)),
                "tag", ENCODER.encodeToString(Arrays.copyOfRange(combined, combined.length - 16, combined.length)));
    }

    public static byte[] decrypt(JsonNode envelope, String algorithm, String keyId,
            byte[] key, byte[] associatedData) throws Exception {
        if (envelope == null || !envelope.isObject() || !"1".equals(envelope.path("version").asText())
                || !algorithm.equals(envelope.path("algorithm").asText())
                || !keyId.equals(envelope.path("keyId").asText())) {
            throw new IllegalStateException("响应信封元数据不一致");
        }
        byte[] iv = DECODER.decode(envelope.path("iv").asText());
        byte[] ciphertext = DECODER.decode(envelope.path("ciphertext").asText());
        byte[] tag = DECODER.decode(envelope.path("tag").asText());
        if (iv.length != 12 || tag.length != 16) {
            throw new IllegalStateException("响应 IV 或认证标签长度不正确");
        }
        byte[] combined = Arrays.copyOf(ciphertext, ciphertext.length + tag.length);
        System.arraycopy(tag, 0, combined, ciphertext.length, tag.length);
        Cipher cipher = cipher(algorithm);
        cipher.init(Cipher.DECRYPT_MODE, keySpec(algorithm, key), new GCMParameterSpec(128, iv));
        cipher.updateAAD(associatedData);
        return cipher.doFinal(combined);
    }

    private static Cipher cipher(String algorithm) throws Exception {
        return "SM4-GCM".equals(algorithm)
                ? Cipher.getInstance("SM4/GCM/NoPadding", new BouncyCastleProvider())
                : Cipher.getInstance("AES/GCM/NoPadding");
    }

    private static SecretKeySpec keySpec(String algorithm, byte[] key) {
        return new SecretKeySpec(key, "SM4-GCM".equals(algorithm) ? "SM4" : "AES");
    }

    private static void requireSuccess(JsonNode result, String requestId) {
        if (result == null || !result.isObject() || !result.path("code").isIntegralNumber()
                || !result.path("msg").isTextual() || !result.has("data")) {
            throw new IllegalStateException("响应不是有效 Result，Request ID=" + requestId);
        }
        if (result.path("code").asInt() != 0) {
            throw new IllegalStateException("调用失败，code=" + result.path("code").asInt()
                    + "，Request ID=" + requestId + "，traceId=" + result.path("traceId").asText(""));
        }
    }

    private static byte[] decodeKey(String encoded, int requiredLength) {
        byte[] key = DECODER.decode(encoded);
        if (key.length != requiredLength) {
            throw new IllegalArgumentException("密钥长度不正确");
        }
        return key;
    }

    private static String environment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("缺少环境变量：" + name);
        }
        return value;
    }
}
