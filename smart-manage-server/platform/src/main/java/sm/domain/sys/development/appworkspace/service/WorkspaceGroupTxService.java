package sm.domain.sys.development.appworkspace.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceGroupEntity;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupDeleteForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMoveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 所有分组结构变动都在同一应用的目录锁内核对版本和父链。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class WorkspaceGroupTxService {
    private final WorkspaceDirectory directory;
    private final WorkspaceGroupMapper mapper;
    private final WorkspaceResources resources;
    private final CurrentUserContext user;

    public WorkspaceGroupEntity save(WorkspaceGroupSaveForm form) {
        long appId = directory.lock(form.application());
        WorkspaceGroupEntity group;
        if (form.id() == null) {
            if (form.version() != null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "新增分组不能指定并发版本");
            }
            group = new WorkspaceGroupEntity();
            group.setAppId(appId);
            group.setCreateUser(user.getUserId());
            group.setVersion(0);
        } else {
            group = current(appId, form.id(), form.version());
        }
        requireParent(appId, form.id(), form.parentId());
        group.setParentId(form.parentId());
        group.setName(form.name().strip());
        group.setNumber(form.number().strip());
        group.setSeq(form.seq());
        group.setUpdateUser(user.getUserId());
        try {
            checkWrite(form.id() == null ? mapper.insert(group) : mapper.updateById(group));
        } catch (DuplicateKeyException exception) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "当前应用已有相同的分组编码", exception);
        }
        return group;
    }

    public void delete(WorkspaceGroupDeleteForm form) {
        long appId = directory.lock(form.application());
        current(appId, form.id(), form.version());
        if (mapper.exists(new LambdaQueryWrapper<WorkspaceGroupEntity>()
                .eq(WorkspaceGroupEntity::getAppId, appId).eq(WorkspaceGroupEntity::getParentId, form.id()))
                || mapper.containsMembers(appId, form.id())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "分组内仍有子分组或开发资源，请移出后再删除");
        }
        checkWrite(mapper.delete(new LambdaQueryWrapper<WorkspaceGroupEntity>()
                .eq(WorkspaceGroupEntity::getAppId, appId)
                .eq(WorkspaceGroupEntity::getId, form.id())
                .eq(WorkspaceGroupEntity::getVersion, form.version())));
    }

    public void move(WorkspaceMoveForm form) {
        // 与资源删除保持锁序一致。业务模块校验资源实际应用、访问权限和本地身份，目录只负责归属关系。
        resources.lock(form.application(), form.kind(), form.resourceId());
        long appId = directory.lock(form.application());
        Long previous = mapper.membership(appId, form.kind(), form.resourceId());
        if (!Objects.equals(previous, form.expectedGroupId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "资源的所属分组已变化，请刷新后重试");
        }
        if (Objects.equals(previous, form.groupId())) {
            return;
        }
        directory.requireGroup(appId, form.groupId());
        if (previous != null) {
            checkWrite(mapper.remove(form.kind(), form.resourceId()));
        }
        if (form.groupId() != null) {
            checkWrite(mapper.assign(appId, form.kind(), form.resourceId(), form.groupId()));
        }
    }

    private WorkspaceGroupEntity current(long appId, Long id, Integer version) {
        var group = mapper.selectById(id);
        if (group == null || group.getAppId() != appId || !group.getVersion().equals(version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "分组不存在或已变化，请刷新后重试");
        }
        return group;
    }

    private void requireParent(long appId, Long id, Long parentId) {
        if (parentId == null) {
            return;
        }
        var parents = new HashMap<Long, Long>();
        for (var group : mapper.selectList(new LambdaQueryWrapper<WorkspaceGroupEntity>()
                .select(WorkspaceGroupEntity::getId, WorkspaceGroupEntity::getParentId)
                .eq(WorkspaceGroupEntity::getAppId, appId))) {
            parents.put(group.getId(), group.getParentId());
        }
        var visited = new HashSet<Long>();
        for (Long ancestor = parentId; ancestor != null; ancestor = parents.get(ancestor)) {
            if (ancestor.equals(id) || !visited.add(ancestor)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "分组不能移动到自身或其下级分组");
            }
            if (!parents.containsKey(ancestor)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "上级分组不存在或不属于所选应用");
            }
        }
    }

    private static void checkWrite(int rows) {
        if (rows != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "分组或资源归属已变化，请刷新后重试");
        }
    }
}
