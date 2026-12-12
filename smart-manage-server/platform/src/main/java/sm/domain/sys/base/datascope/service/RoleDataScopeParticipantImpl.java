package sm.domain.sys.base.datascope.service;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.datascope.contract.RoleDataScopeParticipant;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeOrgMapper;
import sm.domain.sys.base.datascope.model.DataScopeRuleSnapshot;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeEntity;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeOrgEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Component
@RequiredArgsConstructor
public class RoleDataScopeParticipantImpl implements RoleDataScopeParticipant {
    private final RoleDataScopeMapper ruleMapper;
    private final RoleDataScopeOrgMapper ruleOrgMapper;

    @Override
    public void replaceRoleRules(Long roleId, List<DataScopeRuleSnapshot> rules) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("替换数据范围必须在角色分配事务内执行");
        }
        List<RoleDataScopeEntity> oldRules = ruleMapper.selectList(new LambdaQueryWrapper<RoleDataScopeEntity>()
                .eq(RoleDataScopeEntity::getRoleId, roleId));
        if (!oldRules.isEmpty()) {
            ruleOrgMapper.delete(new LambdaQueryWrapper<RoleDataScopeOrgEntity>()
                    .in(RoleDataScopeOrgEntity::getScopeRuleId,
                            oldRules.stream().map(RoleDataScopeEntity::getId).toList()));
        }
        ruleMapper.delete(new LambdaQueryWrapper<RoleDataScopeEntity>()
                .eq(RoleDataScopeEntity::getRoleId, roleId));
        for (DataScopeRuleSnapshot snapshot : rules) {
            RoleDataScopeEntity rule = new RoleDataScopeEntity();
            rule.setRoleId(roleId);
            rule.setResourceType(snapshot.resourceType());
            rule.setAction(snapshot.action());
            rule.setScopeType(snapshot.scopeType());
            if (ruleMapper.insert(rule) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "数据范围规则写入失败");
            }
            for (Long orgId : snapshot.orgIds().stream().distinct().toList()) {
                RoleDataScopeOrgEntity relation = new RoleDataScopeOrgEntity();
                relation.setScopeRuleId(rule.getId());
                relation.setOrgId(orgId);
                if (ruleOrgMapper.insert(relation) != 1) {
                    throw new BizException(ResultEnum.PERSISTENCE_ERROR, "自定义组织写入失败");
                }
            }
        }
    }
}
