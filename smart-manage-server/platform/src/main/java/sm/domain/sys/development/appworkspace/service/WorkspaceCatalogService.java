package sm.domain.sys.development.appworkspace.service;

import java.util.stream.Collectors;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.app.constant.AppPermission;
import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.menu.constant.MenuPermission;
import sm.domain.sys.base.menu.contract.MenuOwnership;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceNavigationMapper;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceAppStatusForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceMenusVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

/** 开发工作台应用及导航命令。基础设置权限仍独立校验。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkspaceCatalogService {
    private final WorkspaceNavigation navigation;
    private final WorkspaceNavigationMapper mapper;
    private final WorkspaceCatalogTxService tx;
    private final MenuOwnership ownership;

    @BizLog("新建开发应用")
    public Long create(AppSaveForm form) {
        StpUtil.checkPermission(AppPermission.SAVE);
        return tx.create(form);
    }

    @BizLog("变更应用上线状态")
    public boolean changeStatus(WorkspaceAppStatusForm form) {
        StpUtil.checkPermission(form.enabled() ? AppPermission.ENABLE : AppPermission.DISABLE);
        return tx.changeStatus(form);
    }

    public WorkspaceMenusVO menus(String application) {
        StpUtil.checkPermissionAnd(MenuPermission.LIST, MenuPermission.DETAIL);
        var state = navigation.read(application, false);
        var draft = state.draft();
        var usage = mapper.usage(state.appId()).stream().collect(Collectors.toMap(WorkspaceNavigationMapper.Usage::menuId, WorkspaceNavigationMapper.Usage::total));
        return new WorkspaceMenusVO(state.baseline(), draft == null ? null : draft.getId(), draft == null ? null : draft.getVersion(),
                draft != null && !draft.getBaseline().equals(state.baseline()), state.live(), navigation.items(draft),
                mapper.features(state.appId()), mapper.permissions(state.appId()), ownership.installedMenuIds(state.appId()), usage);
    }

    @BizLog(value = "保存菜单编排草稿", recordRequest = false)
    public void saveMenus(WorkspaceMenusSaveForm form) {
        StpUtil.checkPermission(MenuPermission.SAVE);
        tx.save(form);
    }

    @BizLog("放弃菜单编排草稿")
    public void discardMenus(WorkspaceMenusCommandForm form) {
        StpUtil.checkPermission(MenuPermission.SAVE);
        tx.finish(form, false);
    }

    @BizLog("应用菜单编排")
    public void applyMenus(WorkspaceMenusCommandForm form) {
        StpUtil.checkPermissionAnd(MenuPermission.SAVE, MenuPermission.ENABLE, MenuPermission.DISABLE);
        tx.finish(form, true);
    }
}
