package sm.domain.sys.openapi.management.service;

import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiCredentialMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiGrantMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiReleaseMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiApplicationEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiCredentialEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiGrantEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.system.exception.BizException;
import sm.system.openapi.OpenApiOperation;
import sm.system.response.ResultEnum;
import sm.system.security.crypto.Sm4Cipher;

/** 外部请求读取凭据、发布状态、授权及代理身份的单一安全边界。 */
@Service
@RequiredArgsConstructor
public class OpenApiRuntimeAccessService {
    private final OpenApiCredentialMapper credentialMapper;
    private final OpenApiApplicationMapper applicationMapper;
    private final OpenApiReleaseMapper releaseMapper;
    private final OpenApiGrantMapper grantMapper;
    private final UserReferenceReader userReferenceReader;
    private final UserAssignmentReader userAssignmentReader;
    private final OrgReferenceReader orgReferenceReader;
    private final Sm4Cipher sm4Helper;
    private final OpenApiTxService txService;

    /** 仅在验签及防重放通过后调用，查不到或伪造的 Key ID 不能刷新使用时间。 */
    public void markCredentialUsed(String keyId, LocalDateTime usedAt) {
        txService.markCredentialUsed(keyId, usedAt);
    }

    public AccessMaterial authenticate(String keyId, String clientIp) {
        OpenApiCredentialEntity credential = credentialMapper.selectOne(
                new LambdaQueryWrapper<OpenApiCredentialEntity>()
                        .eq(OpenApiCredentialEntity::getKeyId, keyId));
        if (credential == null || !Boolean.TRUE.equals(credential.getEnabled())
                || credential.getExpiresAt() != null && !credential.getExpiresAt().isAfter(LocalDateTime.now())) {
            rejectAuthentication();
        }
        OpenApiApplicationEntity application = applicationMapper.selectById(credential.getApplicationId());
        if (application == null || !Boolean.TRUE.equals(application.getEnabled())) {
            rejectAuthentication();
        }
        if (!java.util.Objects.equals(credential.getEncryptionAlgorithm(), application.getEncryptionAlgorithm())) {
            rejectAuthentication();
        }
        validateIp(application, clientIp);
        String algorithm = switch (application.getEncryptionAlgorithm()) {
            case "NONE" -> "NONE";
            case "AES_256_GCM" -> "AES-256-GCM";
            case "SM4_GCM" -> "SM4-GCM";
            default -> throw new BizException(ResultEnum.CONFIG_ERROR, "OpenAPI 加密算法配置无效");
        };
        return new AccessMaterial(application.getId(), application.getNumber(),
                application.getProxyUserId(), null, application.getProxyOrgId(), algorithm,
                credential.getKeyId(), decryptKey(credential.getSigningSecretCipher()),
                decryptOptionalKey(credential.getRequestEncryptionKeyCipher()),
                decryptOptionalKey(credential.getResponseEncryptionKeyCipher()));
    }

    public AccessMaterial authorizeOperation(AccessMaterial material, OpenApiOperation operation) {
        OpenApiReleaseEntity release = releaseMapper.selectOne(new LambdaQueryWrapper<OpenApiReleaseEntity>()
                .select(OpenApiReleaseEntity::getStatus, OpenApiReleaseEntity::getOperationKey,
                        OpenApiReleaseEntity::getApiNumber, OpenApiReleaseEntity::getApiVersion,
                        OpenApiReleaseEntity::getHttpMethod, OpenApiReleaseEntity::getPath)
                .eq(OpenApiReleaseEntity::getOperationKey, operation.operationKey()));
        if (release == null || !"PUBLISHED".equals(release.getStatus())
                || !OpenApiRegistration.compare(operation, release).matched()) {
            throw new BizException(ResultEnum.NOT_FOUND, "OpenAPI 操作未发布");
        }
        long grants = grantMapper.selectCount(new LambdaQueryWrapper<OpenApiGrantEntity>()
                .eq(OpenApiGrantEntity::getApplicationId, material.applicationId())
                .eq(OpenApiGrantEntity::getOperationKey, operation.operationKey()));
        if (grants == 0) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "第三方应用未获授该 API");
        }
        try {
            UserReference user = userReferenceReader.requireEnabled(material.userId());
            OrgReference org = orgReferenceReader.requireAvailable(material.orgId());
            userAssignmentReader.requireAssignment(user.id(), org.id());
            if ("administrator".equalsIgnoreCase(user.username())) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "OpenAPI 代理身份当前不可用");
            }
            return new AccessMaterial(material.applicationId(), material.applicationNumber(), user.id(),
                    user.username(), org.id(), material.algorithm(), material.keyId(),
                    material.signingSecret(), material.requestEncryptionKey(), material.responseEncryptionKey());
        } catch (BizException exception) {
            if (exception.getCode() != ResultEnum.NOT_FOUND.getCode()
                    && exception.getCode() != ResultEnum.PARAM_ERROR.getCode()
                    && exception.getCode() != ResultEnum.PERMISSION_ERROR.getCode()) {
                throw exception;
            }
            throw new BizException(ResultEnum.PERMISSION_ERROR, "OpenAPI 代理身份当前不可用");
        }
    }

    /** 管理端业务试调不读取凭据，但必须复用发布、授权及代理身份校验。 */
    AccessMaterial authorizeManagementTest(Long applicationId, Integer applicationVersion, OpenApiOperation operation) {
        OpenApiApplicationEntity application = applicationMapper.selectById(applicationId);
        if (application == null || !Boolean.TRUE.equals(application.getEnabled())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "第三方应用未启用");
        }
        // 同一应用的代理用户或固定组织可能已经变化，不能按旧页面未确认的身份试调。
        if (!Objects.equals(applicationVersion, application.getVersion())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "第三方应用已变化，请核对后重新选择");
        }
        AccessMaterial material = new AccessMaterial(application.getId(), application.getNumber(),
                application.getProxyUserId(), null, application.getProxyOrgId(), "MANAGEMENT_TEST",
                null, null, null, null);
        return authorizeOperation(material, operation);
    }

    private void validateIp(OpenApiApplicationEntity application, String clientIp) {
        if ("DISABLED".equals(application.getIpPolicyMode())) {
            return;
        }
        List<String> ranges = OpenApiIpRangeMatcher.normalize(application.getIpRanges());
        boolean matches = OpenApiIpRangeMatcher.matches(clientIp, ranges);
        if ("WHITELIST".equals(application.getIpPolicyMode()) && !matches
                || "BLACKLIST".equals(application.getIpPolicyMode()) && matches) {
            // 内部按访问策略拒绝记录，外部在建立凭据前仍统一返回认证失败。
            throw new BizException(ResultEnum.PERMISSION_ERROR, "OpenAPI 访问策略拒绝");
        }
    }

    private byte[] decryptKey(String cipher) {
        try {
            return Base64.getDecoder().decode(sm4Helper.decrypt(cipher));
        } catch (IllegalArgumentException exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "OpenAPI 凭据密钥格式损坏");
        }
    }

    private byte[] decryptOptionalKey(String cipher) {
        return cipher == null ? null : decryptKey(cipher);
    }

    private void rejectAuthentication() {
        throw new BizException(ResultEnum.UNAUTHORIZED, "OpenAPI 请求认证失败");
    }

    public record AccessMaterial(Long applicationId, String applicationNumber,
            Long userId, String username, Long orgId,
            String algorithm, String keyId,
            byte[] signingSecret, byte[] requestEncryptionKey,
            byte[] responseEncryptionKey) {
    }
}
