package sm.domain.sys.development.appworkspace.service;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.appworkspace.converter.WorkspaceGroupConverter;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceGroupEntity;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupDeleteForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMoveForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceAppVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceGroupVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkspaceGroupService {
    private final WorkspaceDirectory directory;
    private final WorkspaceGroupMapper mapper;
    private final WorkspaceGroupConverter converter;
    private final WorkspaceGroupTxService tx;

    public List<WorkspaceAppVO> catalog() {
        return directory.catalog();
    }

    public List<WorkspaceGroupVO> groups(String application) {
        var appId = directory.require(application);
        return mapper.selectList(new LambdaQueryWrapper<WorkspaceGroupEntity>()
                .eq(WorkspaceGroupEntity::getAppId, appId)
                .orderByAsc(WorkspaceGroupEntity::getSeq, WorkspaceGroupEntity::getNumber)).stream().map(converter::toVO).toList();
    }

    @BizLog("保存应用开发分组")
    public WorkspaceGroupVO saveGroup(WorkspaceGroupSaveForm form) {
        return converter.toVO(tx.save(form));
    }

    @BizLog("删除应用开发分组")
    public void deleteGroup(WorkspaceGroupDeleteForm form) {
        tx.delete(form);
    }

    @BizLog("调整开发资源分组")
    public void move(WorkspaceMoveForm form) {
        tx.move(form);
    }
}
