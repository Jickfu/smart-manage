package sm.domain.sys.development.appworkspace.service;

import java.util.HashMap;
import java.util.List;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;

/** 加入资源所属模块的写事务，分组失效时与资源一起回滚。 */
@Service
@RequiredArgsConstructor
public class WorkspaceGroupingService implements WorkspaceGrouping {
    private final WorkspaceDirectory directory;
    private final WorkspaceGroupMapper mapper;
    private final JdbcTemplate jdbc;
    private final CurrentUserContext user;

    @Override
    @AdministratorOnly
    public void assign(String application, String kind, String resourceId, Long groupId) {
        requireWriteTransaction();
        StpUtil.checkPermissionAnd(WorkspacePermission.LIST_PAGE, WorkspacePermission.MOVE);
        long appId = directory.lock(application);
        if (groupId == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择目标分组");
        }
        directory.requireGroup(appId, groupId);
        if (mapper.assign(appId, kind, resourceId, groupId) != 1) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "保存开发资源分组失败");
        }
    }

    @Override
    @AdministratorOnly
    public void copy(String source, String target, List<Long> sourceGroups, List<CopyMember> members) {
        requireWriteTransaction();
        StpUtil.checkPermissionAnd(WorkspacePermission.GROUPS, WorkspacePermission.SAVE_GROUP, WorkspacePermission.MOVE);
        long sourceId = directory.lock(source);
        long targetId = directory.lock(target);
        if (sourceId == targetId || Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM t_sys_workspace_group WHERE app_id=?)", Boolean.class, targetId))) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "只能向新建应用复制功能分组");
        }
        var ids = new HashMap<Long, Long>();
        sourceGroups.forEach(id -> ids.put(id, IdWorker.getId()));
        // 在同一条语句中重建整棵树，父级和子级均使用新标识，避免逐组扫描父链或调用独立保存命令。
        int inserted = jdbc.update("""
                WITH mapping AS (SELECT * FROM unnest(?::bigint[], ?::bigint[]) AS pair(old_id,new_id))
                INSERT INTO t_sys_workspace_group (id,app_id,number,name,parent_id,seq,create_user,update_user)
                SELECT own.new_id, ?, origin.number, origin.name, parent.new_id, origin.seq, ?, ?
                  FROM t_sys_workspace_group origin
                  JOIN mapping own ON own.old_id=origin.id
                  LEFT JOIN mapping parent ON parent.old_id=origin.parent_id
                 WHERE origin.app_id=? AND (origin.parent_id IS NULL OR parent.new_id IS NOT NULL)
                """, sourceGroups.toArray(Long[]::new), sourceGroups.stream().map(ids::get).toArray(Long[]::new),
                targetId, user.getUserId(), user.getUserId(), sourceId);
        if (inserted != sourceGroups.size()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "来源功能分组已变化，请重新预检");
        }
        if (!members.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO t_sys_workspace_member(app_id,kind,resource_id,group_id) VALUES(?,?,?,?)",
                    members.stream().map(link -> new Object[]{targetId, link.kind(), link.targetId(), ids.get(link.sourceGroupId())}).toList());
        }
    }

    @Override
    public void remove(String kind, String resourceId) {
        requireWriteTransaction();
        // 资源已经由其所有者锁定并删除。未分组的资源本来就没有关联，停用应用仍需清理。
        mapper.remove(kind, resourceId);
    }

    private static void requireWriteTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("开发资源归属维护须在调用方的可写事务中执行");
        }
    }
}
