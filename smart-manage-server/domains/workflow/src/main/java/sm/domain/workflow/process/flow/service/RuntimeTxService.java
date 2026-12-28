package sm.domain.workflow.process.flow.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.message.inbox.contract.InboxNotificationCommand;
import sm.domain.sys.message.inbox.contract.InboxNotificationPublisher;
import sm.domain.workflow.process.flow.mapper.CommandMapper;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.mapper.NoticeMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.CommandEntity;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.NoticeEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.domain.workflow.process.flow.model.form.InterventionForm;
import sm.domain.workflow.process.flow.model.form.TaskCompleteForm;
import sm.domain.workflow.process.flow.model.form.TaskReassignForm;
import sm.domain.workflow.process.flow.model.form.WithdrawForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;

import static sm.domain.workflow.process.flow.service.DesignService.require;
import static sm.domain.workflow.process.flow.service.FlowRules.affected;
import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.expected;
import static sm.domain.workflow.process.flow.service.FlowRules.has;
import static sm.domain.workflow.process.flow.service.FlowRules.invalid;
import static sm.domain.workflow.process.flow.service.FlowRules.text;
import static sm.domain.workflow.process.flow.service.FlowRules.write;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class RuntimeTxService {
    private final ExecutionWriter execution;
    private final InstanceMapper instances;
    private final TaskMapper tasks;
    private final CommandMapper commands;
    private final NoticeMapper notices;
    private final UserReferenceReader users;
    private final CurrentUserContext current;
    private final BusinessDirectory directory;
    private final FlowPrivilegeService privilege;
    private final ReleaseMapper releases;
    private final InboxNotificationPublisher publisher;

    private void manager(InstanceEntity instance) {
        if (!current.isAdministrator() && !current.getOrgId().equals(instance.getOrgId())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR);
        }
    }

    private InstanceEntity lockSource(Long id) {
        var original = require(instances.selectById(id));
        directory.require(original.getBusinessType()).lock(original.getBusinessId(), id);
        return execution.lock(id);
    }

    // 仅在请求身份和摘要完全一致时读取已提交的成功回执。回执与意见一起提交。
    private boolean replay(String requestId, String operation, String payload) {
        String request = text(requestId, "请求号", 64);
        try {
            UUID.fromString(request);
        } catch (IllegalArgumentException error) {
            throw invalid("请求号无效");
        }
        String fingerprint;
        try {
            fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((operation + payload).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
        Long actor = current.getUserId();
        var existing = commands.selectOne(new LambdaQueryWrapper<CommandEntity>().eq(CommandEntity::getActorId, actor).eq(CommandEntity::getRequestId, request));
        if (existing != null) {
            check(existing.getDigest().equals(fingerprint), "相同请求号不能更换操作内容");
            return true;
        }
        var entry = new CommandEntity();
        entry.setActorId(actor);
        entry.setRequestId(request);
        entry.setDigest(fingerprint);
        entry.setCreateTime(LocalDateTime.now());
        entry.setVersion(0);
        affected(commands.insert(entry));
        return false;
    }

    private TaskEntity taskOwner(Long id) {
        // 锁前只定位实例与原办理人，避免锁后 selectById 命中同一会话中改派前的任务缓存。
        return require(tasks.selectOne(new LambdaQueryWrapper<TaskEntity>().select(TaskEntity::getInstanceId, TaskEntity::getAssigneeId).eq(TaskEntity::getId, id)));
    }

    void complete(TaskCompleteForm form) {
        var before = taskOwner(form.id());
        Long actor = current.getUserId();
        if (!actor.equals(before.getAssigneeId())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR);
        }
        var instance = execution.lock(before.getInstanceId());
        var task = require(tasks.selectById(form.id()));
        if (!actor.equals(task.getAssigneeId()) || !execution.eligible(instance.getOrgId(), actor)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR);
        }
        if (replay(form.requestId(), "办理", write(form))) {
            return;
        }
        expected(task.getVersion(), form.version());
        check("RUNNING".equals(instance.getStatus()) && instance.getPending().isEmpty() && "TODO".equals(task.getStatus()) && instance.getCurrentNodeId().equals(task.getNodeId()), "任务当前不可办理");
        var graph = execution.graph(instance);
        var node = graph.node(task.getNodeId());
        boolean manual = "manual".equals(task.getNodeType());
        check(form.approved() != null && (!manual || form.approved()), "请确认办理结果");
        String opinion = Objects.toString(form.opinion(), "").trim();
        if (!form.approved() || manual) {
            text(opinion, manual ? "办理内容" : "驳回意见", 2000);
        }
        check(opinion.length() <= 2000, "意见最多2000字");
        if (manual && has(node, "output")) {
            execution.output(instance, graph, node, opinion);
        }
        instance.setTriggerId(actor);
        execution.decide(instance, task, node, form.approved(), opinion, false);
        execution.save(instance);
    }

    void withdraw(WithdrawForm form) {
        var before = require(instances.selectById(form.id()));
        Long actor = current.getUserId();
        if (!actor.equals(before.getApplicantId())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR);
        }
        commands.lockWithdrawal(text(form.requestId(), "请求号", 64), actor);
        if (!execution.eligible(before.getOrgId(), actor)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR);
        }
        if (replay(form.requestId(), "撤回", write(form))) {
            return;
        }
        var instance = lockSource(form.id());
        // 取得来源单据与实例锁前可能已调离。新请求写入回执后会话缓存已清空，按当前任职复核。
        if (!execution.eligible(instance.getOrgId(), actor)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR);
        }
        expected(instance.getVersion(), form.version());
        check(!"ENDED".equals(instance.getStatus()) && !hasDecision(tasks, instance.getId()), "流程已结束或已有审批意见，不能撤回");
        execution.end(instance, WorkflowBusiness.Outcome.WITHDRAWN, actor, null, null);
        execution.save(instance);
    }

    static boolean hasDecision(TaskMapper tasks, Long instanceId) {
        return tasks.exists(new LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getInstanceId, instanceId).eq(TaskEntity::getNodeType, "approval").eq(TaskEntity::getStatus, "DONE"));
    }

    void manage(InterventionForm form, String action) {
        String reason = text(form.reason(), "管理原因", 500);
        // 禁止在校验管理范围前调用其他组织的来源单据或探测其状态。
        if ("terminate".equals(action)) {
            manager(require(instances.selectById(form.id())));
        }
        var instance = "terminate".equals(action) ? lockSource(form.id()) : execution.lock(form.id());
        manager(instance);
        expected(instance.getVersion(), form.version());
        check(!"ENDED".equals(instance.getStatus()), "流程已结束");
        Long actor = current.getUserId();
        switch (action) {
            case "suspend" -> {
                check("RUNNING".equals(instance.getStatus()), "流程不在运行中");
                execution.suspend(instance, reason, actor);
            }
            case "resume" -> {
                check("SUSPENDED".equals(instance.getStatus()), "流程未挂起");
                var release = require(releases.selectOne(new LambdaQueryWrapper<ReleaseEntity>()
                        .eq(ReleaseEntity::getId, instance.getReleaseId()).last("FOR SHARE")));
                if (FlowGraph.restricted(release.getModel())) {
                    privilege.reviewRelease(directory.require(instance.getBusinessType()), release, true);
                }
                var active = execution.seats(instance).stream().filter(task -> "TODO".equals(task.getStatus())).toList();
                check(execution.unavailableSeatIds(instance.getOrgId(), active).isEmpty(), "仍有无效席位，请先改派");
                instance.setStatus("RUNNING");
                instance.setReason(null);
                execution.log(instance, "恢复", reason, null, actor);
                for (var task : active) {
                    if ("approval".equals(task.getNodeType()) && instance.getApplicantId().equals(task.getAssigneeId())) {
                        execution.automatic(instance, task, execution.graph(instance).node(task.getNodeId()));
                    }
                }
            }
            case "terminate" -> {
                check(!"REJECTED".equals(instance.getPending()), "不能覆盖已生效的驳回结论");
                execution.end(instance, WorkflowBusiness.Outcome.TERMINATED, actor, reason, null);
            }
            default -> throw invalid("未知管理操作");
        }
        execution.save(instance);
    }

    void reassign(TaskReassignForm form) {
        String reason = text(form.reason(), "改派原因", 500);
        var instance = execution.lock(taskOwner(form.id()).getInstanceId());
        manager(instance);
        var task = require(tasks.selectById(form.id()));
        expected(task.getVersion(), form.version());
        check("TODO".equals(task.getStatus()) && !"ENDED".equals(instance.getStatus()) && instance.getCurrentNodeId().equals(task.getNodeId()), "只能改派当前未办理的席位");
        Long replacement = form.userId();
        check(execution.eligible(instance.getOrgId(), replacement), "目标人员没有有效任职");
        var seats = execution.seats(instance);
        check(seats.stream().noneMatch(seat -> replacement.equals(seat.getAssigneeId())), "该用户已经在当前节点中");
        var node = execution.graph(instance).node(task.getNodeId());
        boolean self = replacement.equals(instance.getApplicantId()) && "approval".equals(task.getNodeType());
        check(!self || seats.size() == 1 || Set.of("ALL", "RATIO").contains(node.path("mode").asText()), "多人择一时不可改派给申请人");
        String previous = task.getAssigneeName();
        var recipient = users.requireEnabled(replacement);
        task.setAssigneeId(replacement);
        task.setAssigneeName(recipient.name());
        execution.saveTask(task);
        // 改派不改变任务标识。旧分派的提醒即使再次改回原办理人也不能继续投递或重试。
        var obsolete = notices.selectList(new LambdaQueryWrapper<NoticeEntity>()
                .eq(NoticeEntity::getBusinessType, instance.getBusinessType()).eq(NoticeEntity::getBusinessId, instance.getBusinessId())
                .eq(NoticeEntity::getTaskId, task.getId()).in(NoticeEntity::getStatus, "WAITING", "FAILED").last("FOR UPDATE"));
        for (var entry : obsolete) {
            entry.setStatus("CANCELLED");
            affected(notices.updateById(entry));
        }
        execution.log(instance, "改派", Objects.toString(previous, "无人") + " → " + task.getAssigneeName() + "，" + reason, null, current.getUserId());
        if (self) {
            if ("RUNNING".equals(instance.getStatus())) {
                execution.automatic(instance, task, node);
            }
        } else {
            execution.notifyUser(instance, recipient, task.getId(), "有一项改派的任务待处理");
        }
        execution.save(instance);
    }

    // 仅耗时的脚本计算在事务外运行。短事务领取后归还数据库连接，进程中断时允许其他实例接手。
    InstanceEntity claimScript(InstanceEntity observed) {
        if (instances.claimScript(observed.getId(), observed.getVersion()) == 0) {
            return null;
        }
        return require(instances.selectById(observed.getId()));
    }

    private boolean currentStep(InstanceEntity instance, InstanceEntity observed) {
        return Objects.equals(instance.getVersion(), observed.getVersion()) && "RUNNING".equals(instance.getStatus());
    }

    private boolean expiredClaim(InstanceEntity instance) {
        return instance.getScriptClaimUntil() != null && !instances.hasActiveScriptClaim(instance.getId(), instance.getVersion());
    }

    // 只把本次实际推进后的状态交给当前工作者。失去执行权后必须退出，不能跟随其他工作者重复计算。
    InstanceEntity progress(InstanceEntity observed, Object scriptResult) {
        boolean finish = Set.of("APPROVED", "REJECTED").contains(observed.getPending());
        // 发布图与实例所属版本不会变。写入类服务也必须按原单、实例的顺序加锁，避免与撤回或终止互相等待。
        var graph = execution.graph(observed);
        var serviceBinding = graph.service(observed.getCurrentNodeId());
        boolean writing = "ENTER".equals(observed.getPending()) && serviceBinding != null && serviceBinding.service().writes();
        var currentRow = finish || writing ? lockSource(observed.getId()) : execution.lock(observed.getId());
        if (!currentStep(currentRow, observed)) {
            return null;
        }
        var node = graph.node(currentRow.getCurrentNodeId());
        boolean entering = "ENTER".equals(currentRow.getPending());
        boolean script = entering && "script".equals(node.path("type").asText());
        if (script) {
            check(currentRow.getScriptClaimUntil() != null, "脚本计算尚未领取");
        }
        if ("APPROVED".equals(currentRow.getPending()) || script || entering && has(node, "service")) {
            execution.ensureAuthorized(currentRow, true);
        }
        // 等待发布版本上的授权锁也可能消耗剩余租期，取得全部锁后再判断结果是否仍然有效。
        if (expiredClaim(currentRow)) {
            return null;
        }
        if (finish) {
            var outcome = WorkflowBusiness.Outcome.valueOf(currentRow.getPending());
            String serviceCode = outcome == WorkflowBusiness.Outcome.APPROVED ? execution.approvedService(currentRow, graph) : null;
            execution.end(currentRow, outcome, 0L, null, serviceCode);
        } else {
            execution.advance(currentRow, graph, scriptResult);
        }
        execution.save(currentRow);
        return currentRow;
    }

    void failure(InstanceEntity observed, String reason) {
        var instance = execution.lock(observed.getId());
        if (!currentStep(instance, observed) || expiredClaim(instance)) {
            return;
        }
        execution.suspend(instance, reason, 0L);
        execution.save(instance);
    }

    void unavailable(TaskEntity observed) {
        var instance = execution.lock(observed.getInstanceId());
        if (!"RUNNING".equals(instance.getStatus()) || !instance.getPending().isEmpty()) {
            return;
        }
        var task = tasks.selectById(observed.getId());
        if (task != null && "TODO".equals(task.getStatus()) && !execution.eligible(task.getOrgId(), task.getAssigneeId())) {
            execution.suspend(instance, "办理人已无有效任职，请核实后改派", 0L);
            execution.save(instance);
        }
    }

    void retry(InterventionForm form) {
        var entry = require(notices.selectById(form.id()));
        var instance = execution.lock(entry.getInstanceId());
        manager(instance);
        expected(entry.getVersion(), form.version());
        check("FAILED".equals(entry.getStatus()), "只能重试失败消息");
        execution.log(instance, "重试通知", text(form.reason(), "重试原因", 500), null, current.getUserId());
        entry.setAttempts(0);
        entry.setStatus("WAITING");
        entry.setNextTime(LocalDateTime.now());
        affected(notices.updateById(entry));
    }

    private NoticeEntity lockWaitingNotice(NoticeEntity observed) {
        return notices.selectOne(new LambdaQueryWrapper<NoticeEntity>()
                .eq(NoticeEntity::getId, observed.getId()).eq(NoticeEntity::getVersion, observed.getVersion())
                .eq(NoticeEntity::getStatus, "WAITING").last("FOR UPDATE"));
    }

    /** 每条已登记的提醒独立交付。先锁任务再锁提醒，与改派顺序一致，站内消息和投递状态共同提交。 */
    void deliverNotice(NoticeEntity observed) {
        var task = observed.getTaskId() == null
                ? null
                : tasks.selectOne(new LambdaQueryWrapper<TaskEntity>()
                        .eq(TaskEntity::getId, observed.getTaskId()).last("FOR SHARE"));
        var entry = lockWaitingNotice(observed);
        if (entry == null) {
            return;
        }
        entry.setAttempts(entry.getAttempts() + 1);
        // 重试沿用原失效时间。旧批次不能给已办结或已改派的席位补发提醒。
        var expires = entry.getCreateTime().plusDays(180);
        boolean currentAssignment = entry.getTaskId() == null || task != null && "TODO".equals(task.getStatus()) && entry.getRecipientId().equals(task.getAssigneeId());
        if (!expires.isAfter(LocalDateTime.now()) || !currentAssignment || !execution.eligible(entry.getOrgId(), entry.getRecipientId())) {
            entry.setStatus("CANCELLED");
        } else {
            // 抄送只授予通知正文的阅读权，不把收件人引向无权打开的审批材料。
            boolean actionable = task != null || entry.getRecipientId().equals(instances.selectById(entry.getInstanceId()).getApplicantId());
            publisher.publish(new InboxNotificationCommand("workflow.process", "notice:" + entry.getId(), List.of(entry.getRecipientId()),
                    "工作流提醒", entry.getMessage(), "NORMAL", expires, actionable ? "workflow.process.instance" : null,
                    actionable ? entry.getInstanceId().toString() : null, actionable ? "approval" : null,
                    task == null ? null : task.getId().toString()));
            entry.setStatus("SENT");
        }
        affected(notices.updateById(entry));
    }

    // 发布事务已回滚，重新确认同一版本仍在等待，避免迟到的失败覆盖其他工作者的成功或改派取消。
    void noticeFailure(NoticeEntity observed) {
        var entry = lockWaitingNotice(observed);
        if (entry == null) {
            return;
        }
        entry.setAttempts(entry.getAttempts() + 1);
        if (entry.getAttempts() >= 6) {
            entry.setStatus("FAILED");
        } else {
            entry.setNextTime(LocalDateTime.now().plusSeconds(10L * entry.getAttempts()));
        }
        affected(notices.updateById(entry));
    }
}
