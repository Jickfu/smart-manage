package sm.domain.sys.development.appworkspace.service;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;

/** 加入资源所属模块的写事务，分组失效时与资源一起回滚。 */
@Service
@RequiredArgsConstructor
public class WorkspaceGroupingService implements WorkspaceGrouping {
    private final WorkspaceDirectory directory;
    private final WorkspaceGroupMapper mapper;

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
