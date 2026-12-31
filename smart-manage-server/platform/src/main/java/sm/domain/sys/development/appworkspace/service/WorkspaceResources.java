package sm.domain.sys.development.appworkspace.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.sys.development.appworkspace.model.form.WorkspacePageForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

@Component
@RequiredArgsConstructor
class WorkspaceResources {
    private final WorkspaceAccess access;
    private final WorkspaceDirectory directory;
    private final WorkspaceProjection projection;

    PageData<WorkspaceResourceVO> page(WorkspacePageForm request) {
        var kind = request.getKind();
        if (request.isUngrouped() && request.getGroupId() != null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不能同时指定分组与未分组");
        }
        if (request.getObjectKind() != null && (!"BILL".equals(kind) || !java.util.Set.of("BILL", "MASTER_DATA").contains(request.getObjectKind()))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "无效的业务对象类型");
        }
        access.require(kind, false);
        long appId = directory.require(request.getApplication());
        directory.requireGroup(appId, request.getGroupId());
        if (!"FLOW".equals(kind)) {
            return projection.query(appId, request, null);
        }
        var members = directory.memberships(appId, kind);
        Set<String> ids = null;
        if (request.isUngrouped()) {
            ids = members.keySet();
        } else if (request.getGroupId() != null) {
            ids = members.entrySet().stream().filter(entry -> entry.getValue().equals(request.getGroupId())).map(Map.Entry::getKey).collect(Collectors.toSet());
        }
        int size = request.getPageSize();
        int page = request.getPageNum();
        var query = new WorkspaceFlows.Query(request.getApplication(), request.getKeyword(), request.getResourceId(), ids, request.isUngrouped(), (long) (page - 1) * size, size);
        var result = access.flows().page(query);
        return PageData.of(result.total(), page, size, flows(request.getApplication(), members, result.records()));
    }

    List<WorkspaceResourceVO> flows(String application, Map<String, Long> members, List<WorkspaceFlows.Design> designs) {
        return designs.stream().map(item -> new WorkspaceResourceVO(application, "FLOW", item.id(), item.code(), item.name(), members.get(item.id()),
                item.publishedVersion() == 0 ? "DRAFT" : "PUBLISHED", item.publishedVersion() == 0 ? null : String.valueOf(item.publishedVersion()),
                item.updateTime(), null, null, null, null, item.business(), null, null)).toList();
    }

    /** 结构与历史查询均须同时通过工作台授权以及所属资源的列表、详情两层授权。 */
    WorkspaceResourceVO inspect(String application, String kind, String id) {
        var source = find(application, kind, id);
        String type = "BILL".equals(source.kind()) ? ("CODE".equals(source.status()) ? "CODE" : "DESIGN") : source.kind();
        access.require(type, true);
        return source;
    }

    WorkspaceResourceVO find(String application, String kind, String id) {
        var request = new WorkspacePageForm();
        request.setApplication(application);
        request.setKind(kind);
        request.setResourceId(id);
        return page(request).getRecords().stream().findFirst().orElseThrow(() -> new BizException(ResultEnum.NOT_FOUND, "资源不存在或不属于当前应用"));
    }

    List<WorkspaceResourceVO> related(String application, String kind, Set<String> numbers) {
        if (numbers.isEmpty() || !access.allowed(kind, true)) {
            return List.of();
        }
        var request = new WorkspacePageForm();
        request.setApplication(application);
        request.setKind(kind);
        return projection.query(directory.require(application), request, numbers).getRecords();
    }

    void lock(String application, String kind, String resourceId) {
        if ("FLOW".equals(kind)) {
            directory.require(application);
            access.flows().lock(application, resourceId);
        } else {
            projection.lock(find(application, kind, resourceId));
        }
    }
}
