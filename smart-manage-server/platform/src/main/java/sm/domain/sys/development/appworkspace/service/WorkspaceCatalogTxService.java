package sm.domain.sys.development.appworkspace.service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.menu.service.MenuArrangementService;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceNavigationMapper;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceNavigationEntity;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceAppStatusForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class WorkspaceCatalogTxService {
    private final AppDevelopmentService apps;
    private final WorkspaceNavigation navigation;
    private final MenuArrangementService arrangement;
    private final WorkspaceNavigationMapper mapper;
    private final CurrentUserContext user;
    private final JsonMapper json;

    public long create(AppSaveForm form) {
        return apps.create(form, null);
    }

    public boolean changeStatus(WorkspaceAppStatusForm form) {
        apps.changeStatus(form.id(), form.version(), form.enabled());
        return form.enabled() && !mapper.hasRole(form.id());
    }

    public void save(WorkspaceMenusSaveForm form) {
        var state = navigation.read(form.application(), true);
        state.requireVersion(form.id(), form.version());
        state.requireCurrent(form.baseline());
        checkItems(state, form.items());
        arrangement.checkDraftLinks(form.items().stream().map(WorkspaceMenuForm::menu).toList());
        var entity = state.draft();
        if (entity == null) {
            entity = new WorkspaceNavigationEntity();
            entity.setAppId(state.appId());
            entity.setBaseline(state.baseline());
            entity.setCreateUser(user.getUserId());
            entity.setCreateTime(LocalDateTime.now());
            entity.setVersion(0);
        }
        entity.setDraft(json.writeValueAsString(form.items()));
        entity.setUpdateUser(user.getUserId());
        entity.setUpdateTime(LocalDateTime.now());
        requireOne(state.draft() == null ? mapper.insert(entity) : mapper.updateById(entity));
    }

    public void finish(WorkspaceMenusCommandForm form, boolean apply) {
        var state = navigation.read(form.application(), true);
        state.requireVersion(form.id(), form.version());
        if (apply) {
            state.requireCurrent(state.draft().getBaseline());
            var items = navigation.items(state.draft());
            checkItems(state, items);
            var parents = new HashMap<String, String>();
            var enabled = new HashMap<String, Boolean>();
            for (var item : items) {
                parents.put(item.menu().getNumber(), item.parentNumber());
                enabled.put(item.menu().getNumber(), item.enabled());
            }
            arrangement.upsert(items.stream().map(WorkspaceMenuForm::menu).toList(), parents, enabled);
        }
        requireOne(mapper.deleteById(state.draft()));
    }

    private static void checkItems(WorkspaceNavigation.State state, List<WorkspaceMenuForm> items) {
        var live = state.live().stream().collect(Collectors.toMap(item -> item.menu().getNumber(), WorkspaceMenuForm::menu));
        var levels = new HashMap<String, MenuLevelEnum>();
        for (var item : items) {
            var menu = item.menu();
            var original = live.remove(menu.getNumber());
            if (levels.put(menu.getNumber(), menu.getLevel()) != null || !Objects.equals(menu.getAppId(), state.appId())
                    || (original == null
                            ? menu.getId() != null || menu.getVersion() != null
                            : !original.getId().equals(menu.getId())
                                    || !original.getVersion().equals(menu.getVersion()) || original.getLevel() != menu.getLevel())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "菜单编码重复或与当前目录不匹配：" + menu.getNumber());
            }
        }
        if (!live.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编排中不能删除现有入口，请改为停用");
        }
        for (var item : items) {
            if (item.parentNumber() != null && (item.menu().getLevel() == MenuLevelEnum.CATEGORY || levels.get(item.parentNumber()) != MenuLevelEnum.CATEGORY)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "仅页面可选择当前应用的根级分组");
            }
        }
    }

    private static void requireOne(int count) {
        if (count != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "菜单编排草稿已变化，请刷新后重试");
        }
    }
}
