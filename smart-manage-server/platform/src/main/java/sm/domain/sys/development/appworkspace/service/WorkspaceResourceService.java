package sm.domain.sys.development.appworkspace.service;

import java.util.List;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspacePageForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceRelationForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.system.response.PageData;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkspaceResourceService {
    private final WorkspaceResources resources;
    private final WorkspaceRelations relations;
    private final WorkspaceAccess access;

    public PageData<WorkspaceResourceVO> listPage(WorkspacePageForm request) {
        return resources.page(request);
    }

    public List<WorkspaceResourceVO> relations(WorkspaceRelationForm request) {
        StpUtil.checkPermission(WorkspacePermission.LIST_PAGE);
        var source = resources.find(request.application(), request.kind(), request.resourceId());
        String type = "BILL".equals(source.kind()) ? ("CODE".equals(source.status()) ? "CODE" : "DESIGN") : source.kind();
        access.require(type, true);
        return relations.direct(source);
    }
}
