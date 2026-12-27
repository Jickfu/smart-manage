package sm.domain.sys.openapi.management.service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.openapi.common.model.form.OpenApiListForm;
import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiCredentialMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiGrantMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiReleaseMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiApplicationEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiCredentialEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.domain.sys.openapi.management.model.form.OpenApiApplicationSaveForm;
import sm.domain.sys.openapi.management.model.form.OpenApiCredentialCreateForm;
import sm.domain.sys.openapi.management.model.vo.OpenApiGrantVO;
import sm.domain.sys.openapi.management.model.vo.OpenApiGrantedApplicationVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.openapi.OpenApiOperationRegistry;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

/** 第三方应用和 API 目录管理。 */
@Service
@RequiredArgsConstructor
public class OpenApiManagementService {
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Map<String, ListQueryUtil.Field<OpenApiApplicationEntity>> APPLICATION_LIST_FIELDS = Map.of(
            "number", ListQueryUtil.string(OpenApiApplicationEntity::getNumber, true),
            "name", ListQueryUtil.string(OpenApiApplicationEntity::getName, true),
            "enabled", ListQueryUtil.bool(OpenApiApplicationEntity::getEnabled, true));
    private static final Map<String, ListQueryUtil.Field<OpenApiReleaseEntity>> CATALOG_LIST_FIELDS = Map.of(
            "status", ListQueryUtil.enumeration(OpenApiReleaseEntity::getStatus, false),
            "apiVersion", ListQueryUtil.string(OpenApiReleaseEntity::getApiVersion, false),
            "path", ListQueryUtil.string(OpenApiReleaseEntity::getPath, false));
    private final OpenApiApplicationMapper applicationMapper;
    private final OpenApiCredentialMapper credentialMapper;
    private final OpenApiGrantMapper grantMapper;
    private final OpenApiReleaseMapper releaseMapper;
    private final UserReferenceReader userReferenceReader;
    private final OrgReferenceReader orgReferenceReader;
    private final OpenApiOperationRegistry operationRegistry;
    private final OpenApiTxService txService;
    private final OpenApiMarkdownDocumentGenerator markdownDocumentGenerator;
    private final OpenApiApplicationOverviewService overviewService;

    public PageData<Map<String, Object>> applicationList(OpenApiListForm form) {
        LambdaQueryWrapper<OpenApiApplicationEntity> wrapper = new LambdaQueryWrapper<>();
        if (form.getKeyword() != null && !form.getKeyword().isBlank()) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().trim());
            wrapper.and(query -> query.like(OpenApiApplicationEntity::getNumber, keyword)
                    .or().like(OpenApiApplicationEntity::getName, keyword));
        }
        wrapper.eq(form.getEnabled() != null, OpenApiApplicationEntity::getEnabled, form.getEnabled());
        ListQueryUtil.apply(wrapper, form, APPLICATION_LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            wrapper.orderByAsc(OpenApiApplicationEntity::getNumber);
        }
        Page<OpenApiApplicationEntity> page = applicationMapper.selectPage(
                new Page<>(form.getPageNum(), form.getPageSize()), wrapper);
        List<Map<String, Object>> records = new ArrayList<>();
        if (!page.getRecords().isEmpty()) {
            var summaries = overviewService.assembleOverviews(page.getRecords().stream().map(OpenApiApplicationEntity::getId).toList());
            for (OpenApiApplicationEntity entity : page.getRecords()) {
                var summary = summaries.get(entity.getId());
                var row = applicationMap(entity, false);
                row.put("validCredentialCount", summary.validCount());
                row.put("expiringCredentialCount", summary.expiringCount());
                row.put("lastUsedAt", summary.lastUsedAt());
                row.put("grantCount", summary.grantCount());
                row.put("availableGrantCount", summary.availableCount());
                records.add(row);
            }
        }
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(), records);
    }

    public Map<String, Object> applicationDetail(Long id) {
        OpenApiApplicationEntity entity = txService.requireApplication(id);
        Map<String, Object> result = applicationMap(entity, true);
        List<OpenApiGrantVO> grants = overviewService.grants(id);
        result.put("operationKeys", grants.stream().map(OpenApiGrantVO::operationKey).toList());
        result.put("grants", grants);
        result.put("credentials", assembleCredentials(id));
        return result;
    }

    @BizLog("保存第三方应用")
    public Long saveApplication(OpenApiApplicationSaveForm form) {
        return txService.saveApplication(form);
    }

    @BizLog("启停第三方应用")
    public void enableApplication(Long id, Integer version, boolean enabled) {
        txService.enableApplication(id, version, enabled);
    }

    public List<Map<String, Object>> credentialList(Long applicationId) {
        txService.requireApplication(applicationId);
        return assembleCredentials(applicationId);
    }

    private List<Map<String, Object>> assembleCredentials(Long applicationId) {
        return credentialMapper.selectList(new LambdaQueryWrapper<OpenApiCredentialEntity>()
                .select(OpenApiCredentialEntity::getId, OpenApiCredentialEntity::getApplicationId,
                        OpenApiCredentialEntity::getKeyId, OpenApiCredentialEntity::getName,
                        OpenApiCredentialEntity::getEnabled, OpenApiCredentialEntity::getEncryptionAlgorithm,
                        OpenApiCredentialEntity::getExpiresAt, OpenApiCredentialEntity::getLastUsedAt,
                        OpenApiCredentialEntity::getCreateTime, OpenApiCredentialEntity::getVersion)
                .eq(OpenApiCredentialEntity::getApplicationId, applicationId)
                .orderByDesc(OpenApiCredentialEntity::getCreateTime))
                .stream().map(this::credentialMap).toList();
    }

    // 一次性密钥只交付创建者，审计不能持久化凭据包副本。
    @BizLog(value = "创建 OpenAPI 凭据", recordResponse = false)
    public Map<String, Object> createCredential(OpenApiCredentialCreateForm form) {
        byte[] signingSecret = randomBytes(32);
        OpenApiApplicationEntity application = txService.requireApplication(form.applicationId());
        int encryptionKeyLength = switch (application.getEncryptionAlgorithm()) {
            case "AES_256_GCM" -> 32;
            case "SM4_GCM" -> 16;
            case "NONE" -> 0;
            default -> throw new BizException(ResultEnum.CONFIG_ERROR, "OpenAPI 加密算法配置无效");
        };
        byte[] requestKey = encryptionKeyLength == 0 ? null : randomBytes(encryptionKeyLength);
        byte[] responseKey = encryptionKeyLength == 0 ? null : randomBytes(encryptionKeyLength);
        String keyId = "sm_" + compactRandom(18);
        OpenApiCredentialEntity credential = txService.createCredential(form.applicationId(), keyId,
                form.name(), form.expiresAt(), application.getEncryptionAlgorithm(), signingSecret, requestKey, responseKey);
        Map<String, Object> result = credentialMap(credential);
        result.put("signingSecret", Base64.getEncoder().encodeToString(signingSecret));
        if (requestKey != null) {
            result.put("requestEncryptionKey", Base64.getEncoder().encodeToString(requestKey));
            result.put("responseEncryptionKey", Base64.getEncoder().encodeToString(responseKey));
        }
        result.put("oneTimeVisible", true);
        return result;
    }

    @BizLog("启停 OpenAPI 凭据")
    public void enableCredential(Long id, Integer version, boolean enabled) {
        txService.enableCredential(id, version, enabled);
    }

    public PageData<Map<String, Object>> catalogList(OpenApiListForm form) {
        LambdaQueryWrapper<OpenApiReleaseEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(OpenApiReleaseEntity::getId, OpenApiReleaseEntity::getApiNumber,
                OpenApiReleaseEntity::getApiVersion, OpenApiReleaseEntity::getOperationKey,
                OpenApiReleaseEntity::getName, OpenApiReleaseEntity::getHttpMethod, OpenApiReleaseEntity::getPath,
                OpenApiReleaseEntity::getDomainKey, OpenApiReleaseEntity::getDomainName,
                OpenApiReleaseEntity::getApplicationKey, OpenApiReleaseEntity::getApplicationName,
                OpenApiReleaseEntity::getFeatureKey, OpenApiReleaseEntity::getFeatureName,
                OpenApiReleaseEntity::getStatus, OpenApiReleaseEntity::getDescription,
                OpenApiReleaseEntity::getSystemPreset, OpenApiReleaseEntity::getVersion, OpenApiReleaseEntity::getUpdateTime);
        if (form.getKeyword() != null && !form.getKeyword().isBlank()) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().trim());
            wrapper.and(query -> query.like(OpenApiReleaseEntity::getApiNumber, keyword)
                    .or().like(OpenApiReleaseEntity::getName, keyword)
                    .or().like(OpenApiReleaseEntity::getOperationKey, keyword));
        }
        wrapper.eq(form.getDomainKey() != null && !form.getDomainKey().isBlank(),
                OpenApiReleaseEntity::getDomainKey, form.getDomainKey())
                .eq(form.getApplicationKey() != null && !form.getApplicationKey().isBlank(),
                        OpenApiReleaseEntity::getApplicationKey, form.getApplicationKey())
                .eq(form.getFeatureKey() != null && !form.getFeatureKey().isBlank(),
                        OpenApiReleaseEntity::getFeatureKey, form.getFeatureKey());
        ListQueryUtil.apply(wrapper, form, CATALOG_LIST_FIELDS);
        wrapper.orderByAsc(OpenApiReleaseEntity::getApiNumber)
                .orderByDesc(OpenApiReleaseEntity::getApiVersion);
        Page<OpenApiReleaseEntity> page = releaseMapper.selectPage(
                new Page<>(form.getPageNum(), form.getPageSize()), wrapper);
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(),
                page.getRecords().stream().map(this::releaseMap).toList());
    }

    public List<Map<String, Object>> catalogHierarchy() {
        List<OpenApiReleaseEntity> releases = releaseMapper.selectList(
                new LambdaQueryWrapper<OpenApiReleaseEntity>()
                        .select(OpenApiReleaseEntity::getDomainKey, OpenApiReleaseEntity::getDomainName,
                                OpenApiReleaseEntity::getApplicationKey, OpenApiReleaseEntity::getApplicationName,
                                OpenApiReleaseEntity::getFeatureKey, OpenApiReleaseEntity::getFeatureName)
                        .orderByAsc(OpenApiReleaseEntity::getDomainKey)
                        .orderByAsc(OpenApiReleaseEntity::getApplicationKey)
                        .orderByAsc(OpenApiReleaseEntity::getFeatureKey));
        Map<String, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (OpenApiReleaseEntity release : releases) {
            String domainNodeKey = "domain:" + release.getDomainKey();
            nodes.putIfAbsent(domainNodeKey, map("key", domainNodeKey, "parentKey", null,
                    "type", "DOMAIN", "title", release.getDomainName()));
            String applicationNodeKey = "application:" + release.getDomainKey()
                    + "/" + release.getApplicationKey();
            nodes.putIfAbsent(applicationNodeKey, map("key", applicationNodeKey,
                    "parentKey", domainNodeKey, "type", "APPLICATION",
                    "title", release.getApplicationName()));
            String featureNodeKey = "feature:" + release.getDomainKey() + "/"
                    + release.getApplicationKey() + "/" + release.getFeatureKey();
            nodes.putIfAbsent(featureNodeKey, map("key", featureNodeKey,
                    "parentKey", applicationNodeKey, "type", "FEATURE",
                    "title", release.getFeatureName()));
        }
        return List.copyOf(nodes.values());
    }

    public Map<String, Object> catalogDetail(Long id) {
        OpenApiReleaseEntity release = releaseMapper.selectById(id);
        if (release == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "API 版本不存在");
        }
        var detail = releaseMap(release);
        detail.put("requestSchema", release.getRequestSchema());
        detail.put("responseSchema", release.getResponseSchema());
        detail.put("documentation", release.getDocumentation());
        detail.put("requestExample", release.getRequestExample());
        detail.put("responseExample", release.getResponseExample());
        return detail;
    }

    public List<OpenApiGrantedApplicationVO> catalogApplications(Long id) {
        var release = releaseMapper.selectOne(new LambdaQueryWrapper<OpenApiReleaseEntity>()
                .select(OpenApiReleaseEntity::getOperationKey)
                .eq(OpenApiReleaseEntity::getId, id));
        if (release == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "API 版本不存在");
        }
        return grantMapper.selectApplications(release.getOperationKey());
    }

    public byte[] exportCatalog(List<Long> ids) {
        List<OpenApiReleaseEntity> releases = releaseMapper.selectBatchIds(ids).stream()
                .sorted(java.util.Comparator.comparing(OpenApiReleaseEntity::getApiNumber)
                        .thenComparing(OpenApiReleaseEntity::getApiVersion))
                .toList();
        if (releases.size() != ids.stream().distinct().count()) {
            throw new BizException(ResultEnum.NOT_FOUND, "部分 API 版本不存在");
        }
        byte[] document = markdownDocumentGenerator.generate(releases);
        if (document.length > 5 * 1024 * 1024) {
            throw new BizException(ResultEnum.BAD_REQUEST, "导出的 API 文档超过 5 MB，请减少选择数量");
        }
        return document;
    }

    @BizLog("变更 API 版本状态")
    public void updateReleaseStatus(Long id, Integer version, String status) {
        txService.updateReleaseStatus(id, version, status);
    }

    private Map<String, Object> applicationMap(OpenApiApplicationEntity entity, boolean detail) {
        Map<String, Object> result = map("id", entity.getId(), "number", entity.getNumber(),
                "name", entity.getName(), "enabled", entity.getEnabled(),
                "proxyUserId", entity.getProxyUserId(), "proxyOrgId", entity.getProxyOrgId(),
                "authenticationType", entity.getAuthenticationType(),
                "encryptionAlgorithm", entity.getEncryptionAlgorithm(),
                "ipPolicyMode", entity.getIpPolicyMode(), "description", entity.getDescription(),
                "version", entity.getVersion(), "createTime", entity.getCreateTime(),
                "updateTime", entity.getUpdateTime());
        if (detail) {
            result.put("ipRanges", entity.getIpRanges());
            UserReference user = userReferenceReader.require(entity.getProxyUserId());
            OrgReference org = orgReferenceReader.require(entity.getProxyOrgId());
            result.put("proxyUser", map("id", user.id(), "number", user.number(),
                    "name", user.name(), "username", user.username()));
            result.put("proxyOrg", map("id", org.id(), "number", org.number(),
                    "name", org.name(), "namePath", org.namePath()));
        }
        return result;
    }

    private Map<String, Object> credentialMap(OpenApiCredentialEntity entity) {
        return map("id", entity.getId(), "applicationId", entity.getApplicationId(),
                "keyId", entity.getKeyId(), "name", entity.getName(), "enabled", entity.getEnabled(),
                "encryptionAlgorithm", entity.getEncryptionAlgorithm(),
                "expiresAt", entity.getExpiresAt(), "lastUsedAt", entity.getLastUsedAt(),
                "createTime", entity.getCreateTime(), "version", entity.getVersion());
    }

    private Map<String, Object> releaseMap(OpenApiReleaseEntity entity) {
        OpenApiRegistration registration = OpenApiRegistration.check(operationRegistry, entity);
        return map("id", entity.getId(), "apiNumber", entity.getApiNumber(),
                "apiVersion", entity.getApiVersion(), "operationKey", entity.getOperationKey(),
                "name", entity.getName(), "httpMethod", entity.getHttpMethod(), "path", entity.getPath(),
                "domainKey", entity.getDomainKey(), "domainName", entity.getDomainName(),
                "applicationKey", entity.getApplicationKey(), "applicationName", entity.getApplicationName(),
                "featureKey", entity.getFeatureKey(), "featureName", entity.getFeatureName(),
                "status", entity.getStatus(), "description", entity.getDescription(),
                "registrationStatus", registration.status(), "registrationReason", registration.reason(),
                "systemPreset", entity.getSystemPreset(), "registered", registration.matched(),
                "testable", registration.matched() && registration.operation().testable(), "version", entity.getVersion(),
                "updateTime", entity.getUpdateTime());
    }

    private byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        SECURE_RANDOM.nextBytes(bytes);
        return bytes;
    }

    private String compactRandom(int bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(bytes));
    }

    private static Map<String, Object> map(Object... entries) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            result.put((String) entries[index], entries[index + 1]);
        }
        return result;
    }
}
