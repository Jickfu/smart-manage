package sm.domain.sys.development.appworkspace.service;

import java.util.List;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceCompareForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceExtensionsForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceComparisonVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceExtensionsVO;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;
import sm.domain.sys.development.billdesign.service.BillHistoryService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkspaceInsightService {
    private final WorkspaceDirectory directory;
    private final WorkspaceResources resources;
    private final WorkspaceSnapshots snapshots;
    private final WorkspaceExtensions extensions;
    private final BillHistoryService histories;

    public WorkspaceComparisonVO compare(WorkspaceCompareForm request) {
        StpUtil.checkPermission(WorkspacePermission.LIST_PAGE);
        var ref = request.resource();
        var selected = resources.inspect(ref.application(), ref.kind(), ref.resourceId());
        var history = "BILL".equals(selected.kind()) && !"CODE".equals(selected.status()) ? histories.history(selected.number()) : null;
        var versions = snapshots.versions(selected, history);
        String base = request.baseline() == null ? selected.publishedVersion() : request.baseline();
        String next = request.candidate() == null ? versions.getFirst() : request.candidate();
        if (base != null && !versions.contains(base) || !versions.contains(next)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "所选版本不属于该资源，请刷新后重试");
        }
        var candidate = snapshots.load(selected, next);
        var previous = base == null ? null : base.equals(next) ? candidate : snapshots.load(selected, base);
        var changes = WorkspaceDifference.compare(previous, candidate);
        var graph = snapshots.impact(candidate);
        var physical = history == null
                ? List.<BillHistoryVO.Physical>of()
                : histories.physical(selected.number(), history.version(), WorkspaceSnapshots.DRAFT.equals(next) ? null : Integer.valueOf(next));
        return new WorkspaceComparisonVO(versions, base, next, changes, graph.inspect(candidate), extensions.inspect(List.of(candidate)), history, physical);
    }

    public WorkspaceExtensionsVO extensions(WorkspaceExtensionsForm request) {
        StpUtil.checkPermission(WorkspacePermission.LIST_PAGE);
        directory.require(request.application());
        return extensions.inspect(snapshots.bindings(request.application(), request.draft()));
    }
}
