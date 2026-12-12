package sm.domain.sys.base.datascope.contract;

import java.util.List;

import sm.domain.sys.base.datascope.model.DataScopeRuleSnapshot;

/** 在角色分配命令持有角色版本与事务时，整体替换其数据范围规则。 */
public interface RoleDataScopeParticipant {
    void replaceRoleRules(Long roleId, List<DataScopeRuleSnapshot> rules);
}
