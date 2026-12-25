package sm.domain.workflow.process.flow.service;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import sm.domain.sys.message.inbox.contract.InboxNotificationCommand;
import sm.domain.sys.message.inbox.contract.InboxNotificationPublisher;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.mapper.NoticeMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.NoticeEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.system.exception.BizException;

/** 调度唤醒持久化工作。同轮计算结果按实例版本提交，消息通过场景幂等键防重。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class WorkflowWorkerService {
    private final InstanceMapper instances;
    private final TaskMapper tasks;
    private final NoticeMapper notices;
    private final InboxNotificationPublisher publisher;
    private final RuntimeTxService commands;
    private final ExecutionWriter execution;
    private final ScriptRunner scripts;
    private long auditCursor;

    @Scheduled(fixedDelay = 1500)
    public void advancePending() {
        var pending = instances.selectList(new LambdaQueryWrapper<InstanceEntity>().eq(InstanceEntity::getStatus, "RUNNING")
                .ne(InstanceEntity::getPending, "").orderByAsc(InstanceEntity::getUpdateTime).last("LIMIT 20"));
        for (var item : pending) {
            advance(item);
        }
    }

    void advance(InstanceEntity observed) {
        // 每个自动步骤独立提交，达到预算后由下次轮询继续。
        for (int step = 0; step < 24 && observed != null && "RUNNING".equals(observed.getStatus()) && !observed.getPending().isBlank(); step++) {
            try {
                Object result = null;
                if ("ENTER".equals(observed.getPending())) {
                    var node = execution.graph(observed).node(observed.getCurrentNodeId());
                    if ("script".equals(node.path("type").asText())) {
                        execution.ensureAuthorized(observed, false);
                        result = scripts.evaluate(node.path("script").asText(), observed.getVariables());
                    }
                }
                commands.progress(observed, result);
                observed = instances.selectById(observed.getId());
            } catch (RuntimeException failure) {
                // 失败事务退出后登记，不能把回调、脚本或业务异常全文泄露到个人任务。
                String reason = failure instanceof BizException ? "流程配置或业务校验失败，请检查当前步骤" : "流程执行失败，请核对业务回执";
                log.warn("工作流实例 {} 步骤 {} 执行失败，异常类型 {}", observed.getId(), observed.getCurrentNodeId(), failure.getClass().getSimpleName());
                commands.failure(observed, reason);
                return;
            }
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void deliver() {
        var pending = notices.selectList(new LambdaQueryWrapper<NoticeEntity>().eq(NoticeEntity::getStatus, "WAITING")
                .le(NoticeEntity::getNextTime, LocalDateTime.now()).orderByAsc(NoticeEntity::getId).last("LIMIT 50"));
        for (var item : pending) {
            boolean sent = false;
            boolean cancelled = false;
            try {
                var task = item.getTaskId() == null ? null : tasks.selectById(item.getTaskId());
                boolean currentAssignment = item.getTaskId() == null || task != null && "TODO".equals(task.getStatus()) && item.getRecipientId().equals(task.getAssigneeId());
                if (currentAssignment && execution.eligible(item.getOrgId(), item.getRecipientId())) {
                    // 抄送只授予通知正文的阅读权；不把收件人引向无权打开的审批材料。
                    boolean actionable = task != null || item.getRecipientId().equals(instances.selectById(item.getInstanceId()).getApplicantId());
                    publisher.publish(new InboxNotificationCommand("workflow.process", "notice:" + item.getId(), List.of(item.getRecipientId()),
                            "工作流提醒", item.getMessage(), "NORMAL", item.getCreateTime().plusDays(180), actionable ? "workflow.process.instance" : null,
                            actionable ? item.getInstanceId().toString() : null, actionable ? "approval" : null,
                            task == null ? null : task.getId().toString()));
                    sent = true;
                } else {
                    cancelled = true;
                }
            } catch (RuntimeException failure) {
                log.warn("工作流消息 {} 暂未投递", item.getId());
            }
            commands.noticeResult(item, sent, cancelled);
        }
    }

    @Scheduled(fixedDelay = 60000)
    public void inspectAssignments() {
        var pending = tasks.selectList(new LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getStatus, "TODO")
                .gt(TaskEntity::getId, auditCursor).orderByAsc(TaskEntity::getId).last("LIMIT 100"));
        for (var task : pending) {
            auditCursor = task.getId();
            if (!execution.eligible(task.getOrgId(), task.getAssigneeId())) {
                commands.unavailable(task);
            }
        }
        if (pending.size() < 100) {
            auditCursor = 0;
        }
    }
}
