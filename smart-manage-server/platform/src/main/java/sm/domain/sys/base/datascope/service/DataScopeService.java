package sm.domain.sys.base.datascope.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.datascope.mapper.RoleDataScopeMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeOrgMapper;
import sm.domain.sys.base.datascope.model.DataScopeType;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeEntity;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeOrgEntity;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.system.datascope.DataScope;
import sm.system.datascope.DataScopeResolver;
import sm.system.security.context.CurrentUserContext;

/** 解析角色默认、资源默认和操作覆盖，并将多个角色的 Allow 结果合并。 */
@Service
@RequiredArgsConstructor
public class DataScopeService implements DataScopeResolver {
    private final CurrentUserContext currentUserContext;
    private final RoleDataScopeMapper ruleMapper;
    private final RoleDataScopeOrgMapper ruleOrgMapper;
    private final OrgReferenceReader orgReferenceReader;

    @Override
    public DataScope resolve(String resourceType, String action) {
        Long userId = currentUserContext.getUserId();
        if (currentUserContext.isAdministrator()) {
            return new DataScope(true, true, Set.of(), userId);
        }
        Long currentOrgId = currentUserContext.getOrgId();
        List<RoleDataScopeEntity> rules = ruleMapper.selectEffectiveRules(userId, currentOrgId, resourceType, action);
        Set<DataScopeType> scopes = java.util.EnumSet.noneOf(DataScopeType.class);
        List<Long> customRuleIds = new ArrayList<>();
        for (RoleDataScopeEntity rule : rules) {
            DataScopeType scopeType = DataScopeType.valueOf(rule.getScopeType());
            if (scopeType == DataScopeType.ALL) {
                return new DataScope(true, true, Set.of(), userId);
            }
            scopes.add(scopeType);
            if (scopeType == DataScopeType.CUSTOM_ORGS) {
                customRuleIds.add(rule.getId());
            }
        }
        // 各角色共享同一个当前组织，合并范围后只需展开一次子树。
        Set<Long> allowedOrgIds = new HashSet<>();
        if (scopes.contains(DataScopeType.ORG_AND_CHILDREN)) {
            allowedOrgIds.addAll(orgAndChildren(currentOrgId));
        } else if (scopes.contains(DataScopeType.ORG)) {
            allowedOrgIds.add(currentOrgId);
        }
        if (!customRuleIds.isEmpty()) {
            for (RoleDataScopeOrgEntity relation : ruleOrgMapper.selectList(
                    new LambdaQueryWrapper<RoleDataScopeOrgEntity>().in(RoleDataScopeOrgEntity::getScopeRuleId, customRuleIds))) {
                allowedOrgIds.add(relation.getOrgId());
            }
        }
        return new DataScope(false, scopes.contains(DataScopeType.SELF), allowedOrgIds, userId);
    }

    private Set<Long> orgAndChildren(Long rootOrgId) {
        List<OrgReference> organizations = orgReferenceReader.findAll();
        Map<Long, List<Long>> childrenByParent = new HashMap<>();
        for (OrgReference organization : organizations) {
            childrenByParent.computeIfAbsent(organization.parentId(), ignored -> new ArrayList<>())
                    .add(organization.id());
        }
        Set<Long> result = new HashSet<>();
        ArrayDeque<Long> pending = new ArrayDeque<>();
        pending.add(rootOrgId);
        while (!pending.isEmpty()) {
            Long orgId = pending.removeFirst();
            if (result.add(orgId)) {
                pending.addAll(childrenByParent.getOrDefault(orgId, List.of()));
            }
        }
        return result;
    }
}
