package sm.domain.workflow.process.flow.service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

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
    private final RuntimeTxService commands;
    private final ExecutionWriter execution;
    private final ScriptRunner scripts;
    private long auditCursor;

    @Scheduled(fixedDelay = 1500)
    public void advancePending() {
        var pending = instances.selectList(new LambdaQueryWrapper<InstanceEntity>().eq(InstanceEntity::getStatus, "RUNNING")
                .ne(InstanceEntity::getPending, "").apply("(script_claim_until IS NULL OR script_claim_until <= statement_timestamp())")
                .orderByAsc(InstanceEntity::getUpdateTime, InstanceEntity::getId).last("LIMIT 20 FOR UPDATE SKIP LOCKED"));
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
                        observed = commands.claimScript(observed);
                        if (observed == null) {
                            return;
                        }
                        execution.ensureAuthorized(observed, false);
                        result = scripts.evaluate(node.path("script").asText(), observed.getVariables());
                    }
                }
                observed = commands.progress(observed, result);
            } catch (RuntimeException failure) {
                // 失败事务退出后登记，不能把回调、脚本或业务异常全文泄露到个人任务。
                String reason = failure instanceof BizException ? "流程配置或业务校验失败，请检查当前步骤" : "流程执行失败，请核对业务回执";
                log.warn("工作流实例 {} 步骤 {} 执行失败，异常类型 {}", observed.getId(), observed.getCurrentNodeId(), failure.getClass().getSimpleName());
                try {
                    commands.failure(observed, reason);
                } catch (RuntimeException retryFailure) {
                    // 失败登记本身也可能回滚。保留原待办步骤，脚本领取到期后自动接手，不阻塞其余实例。
                    log.warn("工作流实例 {} 登记失败，等待重新推进", observed.getId());
                }
                return;
            }
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void deliver() {
        var pending = notices.selectList(new LambdaQueryWrapper<NoticeEntity>().eq(NoticeEntity::getStatus, "WAITING")
                .le(NoticeEntity::getNextTime, LocalDateTime.now()).orderByAsc(NoticeEntity::getNextTime, NoticeEntity::getId).last("LIMIT 50 FOR UPDATE SKIP LOCKED"));
        for (var item : pending) {
            try {
                commands.deliverNotice(item);
            } catch (RuntimeException failure) {
                log.warn("工作流消息 {} 暂未投递", item.getId());
                try {
                    commands.noticeFailure(item);
                } catch (RuntimeException retryFailure) {
                    // 登记失败不阻断同批消息，未提交的投递记录仍可由下一轮调度领取。
                    log.warn("工作流消息 {} 登记失败，等待重新投递", item.getId());
                }
            }
        }
    }

    @Scheduled(fixedDelay = 60000)
    public void inspectAssignments() {
        var pending = tasks.selectList(new LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getStatus, "TODO")
                .gt(TaskEntity::getId, auditCursor).orderByAsc(TaskEntity::getId).last("LIMIT 100"));
        var byOrg = pending.stream().collect(Collectors.groupingBy(TaskEntity::getOrgId));
        var unavailable = new HashSet<Long>();
        for (var group : byOrg.entrySet()) {
            unavailable.addAll(execution.unavailableSeatIds(group.getKey(), group.getValue()));
        }
        // 批量筛选后仍按任务顺序推进游标，真正挂起前在实例锁内复查当前席位。
        for (var task : pending) {
            auditCursor = task.getId();
            if (unavailable.contains(task.getId())) {
                commands.unavailable(task);
            }
        }
        if (pending.size() < 100) {
            auditCursor = 0;
        }
    }
}
