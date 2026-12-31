package sm.domain.sys.development.appworkspace.service;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.menu.constant.MenuPermission;
import sm.domain.sys.base.user.constant.UserPermission;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkspaceReadinessService {
    private final WorkspaceReadinessTxService tx;
    private final WorkspaceAccess access;

    public WorkspaceReadinessVO inspect(WorkspaceReadinessForm form) {
        StpUtil.checkPermissionAnd(WorkspacePermission.LIST_PAGE, WorkspacePermission.CATALOG, WorkspacePermission.MENUS, MenuPermission.LIST, MenuPermission.DETAIL);
        access.require("DESIGN", true);
        if (form.userId() != null) {
            StpUtil.checkPermission(UserPermission.EFFECTIVE_PERMISSIONS);
        }
        return tx.inspect(form);
    }
}
