package sm.domain.sys.base.datascope.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.datascope.mapper.RoleDataScopeMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeOrgMapper;
import sm.domain.sys.base.datascope.model.DataScopeType;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeEntity;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeOrgEntity;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.system.datascope.DataScope;
import sm.system.datascope.DataScopeResolver;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.security.context.CurrentUserContext;

/** 解析角色默认、资源默认和操作覆盖，并将多个角色的 Allow 结果合并。 */
@Service
@RequiredArgsConstructor
public class DataScopeService implements DataScopeResolver {
    private final CurrentUserContext currentUserContext;
    private final RoleDataScopeMapper ruleMapper;
    private final RoleDataScopeOrgMapper ruleOrgMapper;
    private final OrgReferenceReader orgReferenceReader;
    // 业务资源授权器本身依赖 DataScopeResolver，待注册表完成装配后再从实际解析入口读取。
    private final ObjectProvider<BusinessResourceRegistry> resources;

    @Override
    public DataScope resolve(String resourceType, String action) {
        // 管理员拥有已接入资源的全部范围。未声明的操作不能静默继承角色默认范围。
        resources.getObject().requireDataScopeAction(resourceType, action);
        return resolveActor(currentUserContext.getUserId(), currentUserContext.getOrgId(), currentUserContext.isAdministrator(), resourceType, action);
    }

    DataScope resolveActor(Long userId, Long currentOrgId, boolean administrator, String resourceType, String action) {
        if (administrator) {
            return new DataScope(true, true, Set.of(), userId);
        }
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
            allowedOrgIds.addAll(orgReferenceReader.requireScopeIds(currentOrgId, true));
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
}
