package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import sm.domain.sys.message.inbox.contract.InboxNotificationCommand;
import sm.domain.sys.message.inbox.contract.InboxNotificationPublisher;
import sm.system.time.BusinessTime;

/** 通知登记与单据一起提交，领取、投递、回执各自结束事务。重试永远复用执行标识。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class BillExecutionService {
    private final BillExecutionTxService tx;
    private final ObjectProvider<InboxNotificationPublisher> inbox;

    @Scheduled(fixedDelay = 5000)
    public void dispatch() {
        for (int index = 0; index < 20; index++) {
            var task = tx.claim();
            if (task == null) {
                return;
            }
            String reason = null;
            try {
                inbox.getObject().publish(new InboxNotificationCommand("bill.operation", task.executionId() + ":operator", List.of(task.operatorId()),
                        "单据操作已完成", "操作“" + task.commandKey() + "”已提交。执行标识 " + task.executionId(), "NORMAL", task.createTime().plusDays(30), null, null, null, null));
            } catch (RuntimeException failure) {
                reason = "投递失败";
                log.warn("单据通知未送达 执行标识={} 尝试={} 异常类型={}", task.executionId(), task.attempts(), failure.getClass().getSimpleName());
            }
            tx.finish(task, reason);
        }
    }

    @Scheduled(cron = "0 20 * * * *", zone = BusinessTime.ZONE_NAME)
    public void purge() {
        tx.purge();
    }
}
