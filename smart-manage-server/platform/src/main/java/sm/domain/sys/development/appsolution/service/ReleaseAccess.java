package sm.domain.sys.development.appsolution.service;

import cn.dev33.satoken.stp.StpUtil;

import sm.domain.sys.base.app.constant.AppPermission;
import sm.domain.sys.base.menu.constant.MenuPermission;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Choice;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.billconversion.constant.BillConversionPermission;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.constant.BillObjectPermission;

/** 计划只协调原有命令，不增加单据、菜单或流程的授权。流程权限由装配的参与方复核。 */
final class ReleaseAccess {
    private ReleaseAccess() {
    }

    static void read() {
        StpUtil.checkPermissionAnd(WorkspacePermission.RELEASE_PLAN, WorkspacePermission.CATALOG,
                BillDesignPermission.LIST, BillDesignPermission.DETAIL, BillObjectPermission.LIST, BillConversionPermission.LIST_PAGE, BillConversionPermission.DETAIL, WorkspacePermission.REPORT_CATALOG, WorkspacePermission.REPORT, WorkspacePermission.PRINT_TEMPLATES, WorkspacePermission.HOME_LAYOUT,
                WorkspacePermission.MENUS, MenuPermission.LIST, MenuPermission.DETAIL);
    }

    static void authorize(ApplicationReleaseVO plan) {
        if (plan.mode() == Mode.COPY) {
            StpUtil.checkPermissionAnd(WorkspacePermission.GROUPS, WorkspacePermission.SAVE_GROUP, WorkspacePermission.MOVE, WorkspacePermission.CREATE_APP, AppPermission.SAVE, WorkspacePermission.APPLY_MENUS,
                    MenuPermission.SAVE, MenuPermission.ENABLE, MenuPermission.DISABLE);
        }
        for (var kind : plan.items().stream().filter(item -> !item.shared()).map(Choice::kind).distinct().toList()) {
            switch (kind) {
                case BILL -> StpUtil.checkPermissionAnd(BillDesignPermission.SAVE, BillDesignPermission.PUBLISH);
                case RULE -> StpUtil.checkPermissionAnd(BillConversionPermission.SAVE, BillConversionPermission.PUBLISH);
                case REPORT -> StpUtil.checkPermissionAnd(WorkspacePermission.SAVE_REPORT, WorkspacePermission.PUBLISH_REPORT);
                case PRINT -> StpUtil.checkPermissionAnd(WorkspacePermission.SAVE_PRINT_TEMPLATE, WorkspacePermission.PUBLISH_PRINT_TEMPLATE);
                case HOME -> StpUtil.checkPermissionAnd(WorkspacePermission.SAVE_HOME_LAYOUT, WorkspacePermission.PUBLISH_HOME_LAYOUT);
                case FLOW -> {
                    // 流程读写权限由工作流参与方复核。
                }
            }
        }
    }
}
