package sm.domain.sys.openapi.management.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.openapi.management.mapper.OpenApiCredentialMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiGrantMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiReleaseMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiApplicationEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiGrantEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.domain.sys.openapi.management.model.vo.OpenApiCheckItemVO;
import sm.domain.sys.openapi.management.model.vo.OpenApiGrantVO;
import sm.system.exception.BizException;
import sm.system.openapi.OpenApiOperationRegistry;
import sm.system.response.ResultEnum;

/** 只检查已保存的配置，不使用第三方凭据，也不向业务接口发起请求。 */
@Service
@RequiredArgsConstructor
public class OpenApiApplicationOverviewService {
    private final OpenApiCredentialMapper credentialMapper;
    private final OpenApiGrantMapper grantMapper;
    private final OpenApiReleaseMapper releaseMapper;
    private final OpenApiOperationRegistry registry;
    private final UserReferenceReader userReader;
    private final OrgReferenceReader orgReader;
    private final UserAssignmentReader assignmentReader;
    private final OpenApiTxService txService;

    record Overview(int validCount, int expiringCount, LocalDateTime lastUsedAt, int grantCount, int availableCount) {
    }

    // 只批量读取本页的凭据统计和授权版本，避免按应用循环查库或反查调用日志。
    Map<Long, Overview> assembleOverviews(List<Long> applicationIds) {
        if (applicationIds.isEmpty()) {
            return Map.of();
        }
        LocalDateTime now = LocalDateTime.now();
        var usageById = credentialMapper.selectUsage(applicationIds, now, now.plusDays(7)).stream()
                .collect(Collectors.toMap(OpenApiCredentialMapper.Usage::applicationId, Function.identity()));
        var grantsById = assembleGrants(applicationIds);
        Map<Long, Overview> result = new HashMap<>();
        for (Long id : applicationIds) {
            var usage = usageById.getOrDefault(id, new OpenApiCredentialMapper.Usage(id, 0, 0, null));
            List<OpenApiGrantVO> grants = grantsById.getOrDefault(id, List.of());
            int available = (int) grants.stream().filter(grant -> "PUBLISHED".equals(grant.status())
                    && "MATCHED".equals(grant.registrationStatus())).count();
            result.put(id, new Overview(usage.validCount(), usage.expiringCount(), usage.lastUsedAt(), grants.size(), available));
        }
        return result;
    }

    List<OpenApiGrantVO> grants(Long id) {
        return assembleGrants(List.of(id)).getOrDefault(id, List.of());
    }

    private Map<Long, List<OpenApiGrantVO>> assembleGrants(List<Long> ids) {
        List<OpenApiGrantEntity> grants = grantMapper.selectList(new LambdaQueryWrapper<OpenApiGrantEntity>()
                .select(OpenApiGrantEntity::getApplicationId, OpenApiGrantEntity::getOperationKey)
                .in(OpenApiGrantEntity::getApplicationId, ids)
                .orderByAsc(OpenApiGrantEntity::getOperationKey));
        var keys = grants.stream().map(OpenApiGrantEntity::getOperationKey).collect(Collectors.toSet());
        var releases = releaseMapper.selectGrantReleases(keys).stream()
                .collect(Collectors.toMap(OpenApiReleaseEntity::getOperationKey, this::assembleGrant));
        Map<Long, List<OpenApiGrantVO>> byApplication = new HashMap<>();
        for (OpenApiGrantEntity grant : grants) {
            String key = grant.getOperationKey();
            OpenApiGrantVO summary = releases.get(key);
            if (summary == null) {
                // 即使目录在读取期间变化，也要保留授权标识，避免编辑应用时误删。
                summary = new OpenApiGrantVO(key, null, null, null, null, "MISSING", "未找到授权版本");
            }
            byApplication.computeIfAbsent(grant.getApplicationId(), ignored -> new ArrayList<>()).add(summary);
        }
        return byApplication;
    }

    private OpenApiGrantVO assembleGrant(OpenApiReleaseEntity release) {
        OpenApiRegistration registration = OpenApiRegistration.check(registry, release);
        return new OpenApiGrantVO(release.getOperationKey(), release.getApiNumber(), release.getApiVersion(),
                release.getName(), release.getStatus(), registration.status(), registration.reason());
    }

    public List<OpenApiCheckItemVO> check(Long id) {
        OpenApiApplicationEntity app = txService.requireApplication(id);
        Overview overview = assembleOverviews(List.of(id)).get(id);
        boolean enabled = Boolean.TRUE.equals(app.getEnabled());
        var user = userReader.findByIds(List.of(app.getProxyUserId())).get(app.getProxyUserId());
        var org = orgReader.findByIds(List.of(app.getProxyOrgId())).get(app.getProxyOrgId());
        boolean userValid = user != null && user.enabled() && !"administrator".equalsIgnoreCase(user.username());
        boolean orgValid = org != null && org.enabled() && !org.archived();
        boolean assigned = hasAssignment(app);
        int expiring = overview.expiringCount();
        int valid = overview.validCount();
        int available = overview.availableCount();
        return List.of(
                new OpenApiCheckItemVO("应用状态", enabled, enabled ? "应用已启用" : "应用尚未启用", false),
                new OpenApiCheckItemVO("代理用户", userValid, userValid ? "代理用户正常" : "请选择启用的普通用户", false),
                new OpenApiCheckItemVO("固定组织", orgValid, orgValid ? "固定组织正常" : "请选择启用且未封存的组织", false),
                new OpenApiCheckItemVO("任职关系", assigned, assigned ? "代理用户在固定组织任职" : "代理用户未在固定组织任职", false),
                new OpenApiCheckItemVO("访问凭据", valid > 0, valid == 0
                        ? "无有效凭据"
                        : "有效凭据 " + valid + " 个" + (expiring > 0 ? "，其中 " + expiring + " 个将在 7 天内到期" : ""), expiring > 0),
                new OpenApiCheckItemVO("API 授权", available > 0,
                        "已授权 " + overview.grantCount() + " 个，已发布且注册匹配 " + available + " 个",
                        available > 0 && available < overview.grantCount()));
    }

    private boolean hasAssignment(OpenApiApplicationEntity app) {
        try {
            assignmentReader.requireAssignment(app.getProxyUserId(), app.getProxyOrgId());
            return true;
        } catch (BizException exception) {
            if (exception.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
                throw exception;
            }
            return false;
        }
    }
}
