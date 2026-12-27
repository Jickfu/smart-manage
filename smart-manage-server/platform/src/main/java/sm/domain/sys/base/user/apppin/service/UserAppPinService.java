package sm.domain.sys.base.user.apppin.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.app.model.vo.AppVO;
import sm.domain.sys.base.app.service.AppService;
import sm.domain.sys.base.user.apppin.mapper.UserAppPinMapper;
import sm.domain.sys.base.user.apppin.model.vo.PinnedAppVO;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.context.CurrentUserContext;

@Service
@RequiredArgsConstructor
public class UserAppPinService {
    private final CurrentUserContext currentUserContext;
    private final AppService appService;
    private final UserAppPinMapper mapper;
    private final UserAppPinTxService txService;
    private final SessionCredentialGuard sessionCredentialGuard;

    public List<PinnedAppVO> listCurrentUserPins() {
        Long orgId = currentUserContext.getOptionalOrgId();
        return mapper.selectUserPins(currentUserContext.getUserId(), orgId,
                currentUserContext.isAdministrator());
    }

    public void pin(String appNumber) {
        Long userId = currentUserContext.getUserId();
        if ("builtin:inbox".equals(appNumber.trim())) {
            txService.pinInbox(userId);
            return;
        }
        // 只有个人消息中心可在无组织会话中维护，业务应用仍须复核当前任职。
        sessionCredentialGuard.requireOrganization();
        AppVO app = appService.getUserAppByNumber(userId, appNumber.trim());
        txService.pin(userId, app.getId());
    }

    public void unpin(String appNumber) {
        if ("builtin:inbox".equals(appNumber.trim())) {
            txService.unpinInbox(currentUserContext.getUserId());
            return;
        }
        sessionCredentialGuard.requireOrganization();
        txService.unpin(currentUserContext.getUserId(), appNumber.trim());
    }
}
