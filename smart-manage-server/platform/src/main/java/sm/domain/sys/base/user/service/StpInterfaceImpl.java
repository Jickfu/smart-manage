package sm.domain.sys.base.user.service;

import java.util.List;

import cn.dev33.satoken.stp.StpInterface;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.system.security.context.CurrentUserContext;

/**
 * 自定义权限加载接口实现类
 *
 * @author Chekfu
 */
@Component
@RequiredArgsConstructor
public class StpInterfaceImpl implements StpInterface {
    private final CurrentUserContext currentUserContext;
    private final UserAuthorizationAccessor authorizationAccessor;

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        if (currentUserContext.isAdministrator()) {
            return List.of("*");
        }
        long userId = Long.parseLong(String.valueOf(loginId));
        Long orgId = currentUserContext.getOptionalOrgId();
        return orgId == null ? List.of() : authorizationAccessor.get(userId, orgId).getPermissionNumbers();
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        if (currentUserContext.isAdministrator()) {
            return List.of("administrator");
        }
        long userId = Long.parseLong(String.valueOf(loginId));
        Long orgId = currentUserContext.getOptionalOrgId();
        return orgId == null ? List.of() : authorizationAccessor.get(userId, orgId).getRoleNumbers();
    }
}
