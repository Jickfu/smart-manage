package sm.domain.sys.development.billdesign.service;

import java.util.function.Supplier;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 仅供工作流核验活动轮次、申请人和组织后，在当前单据事务内使用。
 * 不切换登录会话，不向异步线程传播；嵌套的引用、草稿和反写沿用同一申请人。
 */
record BillWorkflowIdentity(long userId, long orgId, boolean administrator) {
    private static final ThreadLocal<BillWorkflowIdentity> ACTIVE = new ThreadLocal<>();

    static BillWorkflowIdentity current() {
        return ACTIVE.get();
    }

    static <T> T run(long userId, long orgId, boolean administrator, Supplier<T> action) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || userId <= 0 || orgId <= 0 || current() != null) {
            throw new IllegalStateException("流程单据身份需要独立的可写事务上下文");
        }
        ACTIVE.set(new BillWorkflowIdentity(userId, orgId, administrator));
        try {
            return action.get();
        } finally {
            ACTIVE.remove();
        }
    }

    static void requireInteractive() {
        // 代码单据仍由原业务模块基于登录态授权，不能把审批人的会话借给后台任务。
        if (current() != null) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "此代码单据尚未开放流程申请人授权");
        }
    }
}
