package sm.domain.sys.base.datascope.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.common.constant.UserConstant;
import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.ResultEnum;

/** 运行时从受信单据上下文取人，投用预检允许诊断待上线的资源。两者都不借用调用人会话。 */
@Service
@RequiredArgsConstructor
public class UserDataScopeService implements UserDataScopeReader {
    private final BusinessResourceRegistry resources;
    private final UserReferenceReader users;
    private final OrganizationMemberReader members;
    private final DataScopeService scopes;

    @Override
    public DataScope resolveFor(long userId, long orgId, String resourceType, String action) {
        resources.requireConfigurableAction(resourceType, action);
        var user = users.requireEnabled(userId);
        if (!members.availableOrgIds(userId).contains(orgId)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "用户未在指定组织有效任职");
        }
        return scopes.resolveActor(userId, orgId, UserConstant.SUPER_ADMIN.equals(user.username()), resourceType, action);
    }
}
