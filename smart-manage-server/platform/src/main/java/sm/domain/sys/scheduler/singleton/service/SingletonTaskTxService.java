package sm.domain.sys.scheduler.singleton.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.scheduler.singleton.model.entity.SingletonTaskEntity;
import sm.domain.sys.scheduler.singleton.model.form.SingletonListForm;
import sm.system.exception.BizException;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

/** 管理端期望状态与事件在同一事务提交。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class SingletonTaskTxService {
    private final SingletonTaskAccessor accessor;

    // 两次查询共享任务快照和事务起始时间，避免状态更新或心跳刚好过期时总数与当前页不符。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, rollbackFor = Exception.class)
    public PageData<SingletonTaskEntity> listPage(SingletonListForm form, ListSqlQuery filters) {
        return accessor.listPage(form, filters);
    }

    public void control(String number, int version, boolean requested) {
        if (accessor.control(number, version, requested) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "任务已变更或不允许控制，请刷新后重试");
        }
    }
}
