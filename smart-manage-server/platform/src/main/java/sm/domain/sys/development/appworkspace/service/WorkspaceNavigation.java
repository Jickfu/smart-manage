package sm.domain.sys.development.appworkspace.service;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.menu.service.MenuArrangementService;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceNavigationMapper;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceNavigationEntity;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 编排草稿与应用运行目录各自维护并发版本。应用时按整棵树核对，包含筛选列表之外的菜单。 */
@Component
@RequiredArgsConstructor
class WorkspaceNavigation {
    private final WorkspaceDirectory directory;
    private final WorkspaceNavigationMapper mapper;
    private final MenuArrangementService arrangement;
    private final JsonMapper json;

    record State(long appId, String baseline, List<WorkspaceMenuForm> live, WorkspaceNavigationEntity draft) {
        void requireVersion(Long id, Integer version) {
            boolean mismatch = draft == null ? id != null || version != null : !draft.getId().equals(id) || !draft.getVersion().equals(version);
            if (mismatch) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "菜单编排草稿已变化，请刷新后重试");
            }
        }

        void requireCurrent(String expected) {
            if (!baseline.equals(expected) || draft != null && !baseline.equals(draft.getBaseline())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "运行菜单已变化，请核对差异并重新编排");
            }
        }
    }

    State read(String application, boolean lock) {
        long appId = directory.require(application);
        if (lock) {
            // 新增菜单依赖应用外键，取得应用排他锁后再查菜单，覆盖同时新增的行。
            var domain = mapper.lockDomain(appId);
            if (domain == null || !Objects.equals(domain, mapper.lockApp(appId)) || directory.require(application) != appId) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "应用已变化，请刷新后重试");
            }
        }
        var entries = arrangement.snapshot(appId, lock);
        var live = entries.stream().map(entry -> new WorkspaceMenuForm(entry.menu(), entry.parentNumber(), entry.enabled())).toList();
        String baseline = entries.stream().map(entry -> entry.menu().getId() + "." + entry.menu().getVersion())
                .collect(Collectors.joining(",", appId + "/", ""));
        return new State(appId, baseline, live, mapper.draft(appId));
    }

    List<WorkspaceMenuForm> items(WorkspaceNavigationEntity draft) {
        return draft == null ? List.of() : Arrays.asList(json.readValue(draft.getDraft(), WorkspaceMenuForm[].class));
    }
}
