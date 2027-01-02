package sm.domain.sys.development.appworkspace.service;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.fileconfig.constant.FileConfigPermission;
import sm.domain.sys.development.appsolution.constant.AppSolutionPermission;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.sys.development.billconversion.constant.BillConversionPermission;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.constant.BillObjectPermission;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 查询目录不会授予原资源权限。设计稿与代码声明来自两个独立的授权入口。 */
@Component
@RequiredArgsConstructor
class WorkspaceAccess {
    private final ObjectProvider<WorkspaceFlows> flows;

    WorkspaceFlows flows() {
        var provider = flows.getIfAvailable();
        if (provider == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "未启用流程设计");
        }
        return provider;
    }

    boolean allowed(String kind, boolean detail) {
        return switch (kind) {
            case "BILL" -> allowed("DESIGN", detail) || allowed("CODE", detail);
            case "DESIGN" -> granted(BillDesignPermission.LIST, BillDesignPermission.DETAIL, detail);
            case "CODE" -> granted(BillObjectPermission.LIST, BillObjectPermission.DETAIL, detail);
            case "RULE" -> StpUtil.hasPermission(BillObjectPermission.LIST) && granted(BillConversionPermission.LIST_PAGE, BillConversionPermission.DETAIL, detail);
            case "REPORT" -> granted(WorkspacePermission.REPORT_CATALOG, WorkspacePermission.REPORT, detail);
            case "PRINT" -> granted(WorkspacePermission.REPORT_CATALOG, WorkspacePermission.PRINT_TEMPLATES, detail);
            case "STORAGE" -> StpUtil.hasPermission(FileConfigPermission.DETAIL);
            case "HOME" -> StpUtil.hasPermission(WorkspacePermission.HOME_LAYOUT) && allowed("REPORT", true);
            case "SOLUTION" -> granted(AppSolutionPermission.LIST_PAGE, AppSolutionPermission.DETAIL, detail);
            case "FLOW" -> flows.getIfAvailable() != null && (detail ? flows().canInspect() : flows().canList());
            default -> false;
        };
    }

    void require(String kind, boolean detail) {
        if (!allowed(kind, detail)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "没有查看该类开发资源的权限");
        }
    }

    private boolean granted(String list, String inspect, boolean detail) {
        return StpUtil.hasPermission(list) && (!detail || StpUtil.hasPermission(inspect));
    }
}
