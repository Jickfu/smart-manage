package sm.domain.workflow.process.flow.service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.mapper.EventMapper;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.mapper.NoticeMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.EventEntity;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.NoticeEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.system.workflow.WorkflowBusiness;

import static sm.domain.workflow.process.flow.service.FlowRules.Vote;
import static sm.domain.workflow.process.flow.service.FlowRules.affected;
import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.has;
import static sm.domain.workflow.process.flow.service.FlowRules.invalid;
import static sm.domain.workflow.process.flow.service.FlowRules.text;
import static sm.domain.workflow.process.flow.service.FlowRules.variables;
import static sm.domain.workflow.process.flow.service.FlowRules.vote;
import static sm.domain.workflow.process.flow.service.FlowRules.write;

/** 只参与调用方事务。实例行锁串行化同一轮的节点推进、投票、撤回和管理命令。 */
@Component
@RequiredArgsConstructor
class ExecutionWriter {
    private final InstanceMapper instances;
    private final ReleaseMapper releases;
    private final TaskMapper tasks;
    private final EventMapper events;
    private final NoticeMapper notices;
    private final UserReferenceReader users;
    private final OrganizationMemberReader members;
    private final BusinessDirectory directory;

    InstanceEntity lock(Long id) {
        check(id != null, "流程实例不能为空");
        return DesignService.require(instances.selectOne(new LambdaQueryWrapper<InstanceEntity>().eq(InstanceEntity::getId, id).last("FOR UPDATE")));
    }

    FlowGraph graph(InstanceEntity instance) {
        var provider = directory.require(instance.getBusinessType());
        return FlowGraph.released(provider, DesignService.require(releases.selectById(instance.getReleaseId())).getModel(), directory::require);
    }

    void ensureAuthorized(InstanceEntity instance, boolean lock) {
        // 交付事务持共享锁到提交，管理员收回授权与服务回写存在明确的先后顺序。
        var query = new LambdaQueryWrapper<ReleaseEntity>().eq(ReleaseEntity::getId, instance.getReleaseId());
        if (lock) {
            query.last("FOR SHARE");
        }
        FlowPrivilegeService.requireAuthorized(DesignService.require(releases.selectOne(query)));
    }

    void save(InstanceEntity instance) {
        // 步骤提交、挂起或撤回都会更换实例版本，旧脚本领取不得延误恢复后的新工作。
        instance.setScriptClaimUntil(null);
        instance.setUpdateTime(LocalDateTime.now());
        affected(instances.updateById(instance));
    }

    void log(InstanceEntity instance, String action, String opinion, String edgeId, Long actor) {
        var event = new EventEntity();
        event.setInstanceId(instance.getId());
        event.setBusinessType(instance.getBusinessType());
        event.setBusinessId(instance.getBusinessId());
        event.setNumber(instance.getNumber());
        event.setOrgId(instance.getOrgId());
        event.setNodeId(instance.getCurrentNodeId());
        event.setNodeName(instance.getCurrentNodeName());
        event.setActorId(actor);
        event.setActorName(actor == 0L ? "系统" : users.require(actor).name());
        event.setAction(action);
        event.setOpinion(opinion);
        event.setEdgeId(edgeId);
        event.setCreateTime(LocalDateTime.now());
        event.setVersion(0);
        affected(events.insert(event));
    }

    void notifyUser(InstanceEntity instance, UserReference recipient, Long taskId, String message) {
        registerNotice(instance, recipient.id(), recipient.name(), taskId, message);
    }

    private void notifyApplicant(InstanceEntity instance, String message) {
        // 申请人账号删除不能阻断审批或回写。登记使用本轮快照，投递时再核验有效任职。
        registerNotice(instance, instance.getApplicantId(), instance.getApplicantName(), null, message);
    }

    private void registerNotice(InstanceEntity instance, Long recipientId, String recipientName, Long taskId, String message) {
        var notice = new NoticeEntity();
        notice.setInstanceId(instance.getId());
        notice.setBusinessType(instance.getBusinessType());
        notice.setBusinessId(instance.getBusinessId());
        notice.setOrgId(instance.getOrgId());
        notice.setNumber(instance.getNumber());
        notice.setRecipientName(recipientName);
        notice.setTaskId(taskId);
        notice.setRecipientId(recipientId);
        notice.setMessage(message);
        notice.setStatus("WAITING");
        notice.setAttempts(0);
        notice.setVersion(0);
        notice.setCreateTime(LocalDateTime.now());
        notice.setNextTime(notice.getCreateTime());
        affected(notices.insert(notice));
    }

    /** 推进一个已领取的步骤，完成后持久化新的等待点。脚本结果来自事务外隔离进程。 */
    void advance(InstanceEntity instance, FlowGraph graph, Object scriptOutput) {
        var node = graph.node(instance.getCurrentNodeId());
        if ("ROUTE".equals(instance.getPending())) {
            route(instance, graph);
            return;
        }
        check("ENTER".equals(instance.getPending()), "未知步骤");
        log(instance, "进入节点", null, null, 0L);
        switch (node.path("type").asText()) {
            case "approval", "manual" -> {
                nodeNotice(instance, node, "enterMessage");
                assign(instance, node);
            }
            case "message" -> {
                var recipients = resolve(instance, node);
                String message = noticeText(instance, node, "message");
                if (recipients.isEmpty() && node.path("userIds").isEmpty() && node.path("roleIds").isEmpty() && !node.path("leaders").asBoolean() && !has(node, "participantVariable")) {
                    notifyApplicant(instance, message);
                } else {
                    check(!recipients.isEmpty(), "没有有效消息收件人");
                    var references = users.requireEnabledByIds(recipients);
                    for (Long recipient : recipients) {
                        notifyUser(instance, references.get(recipient), null, message);
                    }
                }
                log(instance, "登记通知", null, null, 0L);
                instance.setPending("ROUTE");
            }
            case "script" -> {
                if (has(node, "service")) {
                    check(Boolean.TRUE.equals(scriptOutput), "脚本未调用已授权的业务服务");
                }
                if (has(node, "output")) {
                    output(instance, graph, node, scriptOutput);
                }
                log(instance, "脚本执行成功", null, null, 0L);
                instance.setPending("ROUTE");
            }
            case "end" -> instance.setPending("APPROVED");
            case "start", "gateway", "service" -> instance.setPending("ROUTE");
            default -> throw invalid("无法执行未知步骤");
        }
        var binding = graph.service(instance.getCurrentNodeId());
        if (binding != null) {
            // 服务调用、返回变量和待选路状态一起提交。后续驳回或撤回不自动撤销服务已写入的数据。
            var context = new WorkflowBusiness.ServiceContext(instance.getBusinessType(), instance.getBusinessId(), instance.getId(), instance.getOrgId(), instance.getTriggerId(),
                    instance.getApplicantId(), instance.getSubmitterId());
            var values = variables(instance.getVariables());
            var result = binding.execute(context, values);
            if (!binding.output().isEmpty()) {
                graph.assign(values, binding.output(), result);
                instance.setVariables(write(values));
            }
            log(instance, "业务服务调用成功", binding.service().name(), null, 0L);
        }
    }

    void output(InstanceEntity instance, FlowGraph graph, JsonNode node, Object value) {
        Map<String, Object> inputs = variables(instance.getVariables());
        graph.assign(inputs, node.path("output").asText(), value);
        instance.setVariables(write(inputs));
    }

    void route(InstanceEntity instance, FlowGraph graph) {
        var edge = graph.next(instance.getCurrentNodeId(), variables(instance.getVariables()));
        log(instance, "选择分支", edge.path("label").asText(), edge.path("id").asText(), 0L);
        String next = edge.path("target").asText();
        instance.setCurrentNodeId(next);
        instance.setCurrentNodeName(graph.node(next).path("name").asText());
        instance.setPending("ENTER");
    }

    private Set<Long> ids(JsonNode rows) {
        Set<Long> result = new LinkedHashSet<>();
        for (JsonNode row : rows) {
            check(row.asLong() > 0, "人员或角色标识无效");
            result.add(row.asLong());
        }
        return result;
    }

    private List<Long> resolve(InstanceEntity instance, JsonNode node) {
        var participants = ids(node.path("userIds"));
        if (has(node, "participantVariable")) {
            Object supplied = variables(instance.getVariables()).get(node.path("participantVariable").asText());
            if (supplied != null) {
                for (String raw : supplied.toString().split(",")) {
                    if (raw.trim().matches("[1-9][0-9]{0,18}")) {
                        try {
                            participants.add(Long.valueOf(raw.trim()));
                        } catch (NumberFormatException overflow) {
                            // 超出 Long 范围的标识与不存在的人员一样不构成席位。无人时仍须创建可改派的待办。
                            continue;
                        }
                    }
                }
            }
        }
        return members.resolveMembers(instance.getOrgId(), participants, ids(node.path("roleIds")), node.path("leaders").asBoolean());
    }

    private void assign(InstanceEntity instance, JsonNode node) {
        var participants = new LinkedHashSet<>(resolve(instance, node));
        boolean approval = "approval".equals(node.path("type").asText());
        String mode = node.path("mode").asText("FIRST");
        if (approval && participants.size() > 1 && Set.of("FIRST", "ANY").contains(mode)) {
            participants.remove(instance.getApplicantId());
        }
        instance.setPending("");
        if (participants.isEmpty()) {
            createTask(instance, node, null, null);
            suspend(instance, "没有合格办理人，请在任务监控改派后恢复", 0L);
            return;
        }
        check(participants.size() <= 500, "单个节点办理人数超过限制");
        var references = users.requireEnabledByIds(participants);
        TaskEntity self = null;
        for (Long person : participants) {
            var reference = references.get(person);
            var task = createTask(instance, node, person, reference.name());
            if (approval && person.equals(instance.getApplicantId())) {
                self = task;
            } else {
                notifyUser(instance, reference, task.getId(), "有一项新的工作流任务待处理");
            }
        }
        if (self != null) {
            automatic(instance, self, node);
        }
    }

    private TaskEntity createTask(InstanceEntity instance, JsonNode node, Long person, String name) {
        var task = new TaskEntity();
        task.setInstanceId(instance.getId());
        task.setNumber(instance.getNumber());
        task.setOrgId(instance.getOrgId());
        task.setBusinessType(instance.getBusinessType());
        task.setBusinessId(instance.getBusinessId());
        task.setApplicantName(instance.getApplicantName());
        task.setNodeId(instance.getCurrentNodeId());
        task.setNodeName(instance.getCurrentNodeName());
        task.setNodeType(node.path("type").asText());
        task.setAssigneeId(person);
        task.setAssigneeName(name);
        task.setStatus("TODO");
        task.setVersion(0);
        task.setCreateTime(LocalDateTime.now());
        task.setUpdateTime(task.getCreateTime());
        affected(tasks.insert(task));
        return task;
    }

    private String noticeText(InstanceEntity instance, JsonNode node, String field) {
        String source = node.path(field).asText();
        if (!NoticeTemplate.enabled(node, field)) {
            return source;
        }
        // 进入、离开通知也可能由人工办理或改派触发。统一在登记前锁定授权，重试只投递本次已冻结的正文。
        ensureAuthorized(instance, true);
        return NoticeTemplate.render(source, variables(instance.getVariables()));
    }

    private void nodeNotice(InstanceEntity instance, JsonNode node, String field) {
        if (has(node, field)) {
            notifyApplicant(instance, text(noticeText(instance, node, field), "节点通知", 2000));
            log(instance, "enterMessage".equals(field) ? "登记进入通知" : "登记离开通知", null, null, 0L);
        }
    }

    void automatic(InstanceEntity instance, TaskEntity task, JsonNode node) {
        decide(instance, task, node, true, "同意（自动审批）", true);
    }

    void decide(InstanceEntity instance, TaskEntity task, JsonNode node, boolean approved, String opinion, boolean automatic) {
        task.setStatus("DONE");
        task.setOpinion(opinion);
        task.setApproved(approved);
        saveTask(task);
        boolean manual = "manual".equals(task.getNodeType());
        String action = automatic ? "同意（申请人与审批人为同一人）" : manual ? "完成人工任务" : approved ? "同意" : "驳回";
        log(instance, action, opinion, null, automatic ? 0L : task.getAssigneeId());
        List<TaskEntity> seats = seats(instance);
        int yes = 0, no = 0;
        for (var seat : seats) {
            if (Boolean.TRUE.equals(seat.getApproved())) {
                yes++;
            }
            if (Boolean.FALSE.equals(seat.getApproved())) {
                no++;
            }
        }
        Vote verdict = vote(node, seats.size(), yes, no);
        if (verdict == Vote.WAIT) {
            return;
        }
        // 离开通知随本节点最终结果提交，等待中的每一票均不重复发送。
        nodeNotice(instance, node, "leaveMessage");
        closeTasks(seats);
        instance.setPending(verdict == Vote.PASS ? "ROUTE" : "REJECTED");
    }

    void closeTasks(List<TaskEntity> seats) {
        for (var seat : seats) {
            if ("TODO".equals(seat.getStatus())) {
                seat.setStatus("CANCELLED");
                saveTask(seat);
            }
        }
    }

    void saveTask(TaskEntity task) {
        task.setUpdateTime(LocalDateTime.now());
        affected(tasks.updateById(task));
    }

    List<TaskEntity> seats(InstanceEntity instance) {
        return tasks.selectList(new LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getInstanceId, instance.getId())
                .eq(TaskEntity::getNodeId, instance.getCurrentNodeId()).ne(TaskEntity::getStatus, "CANCELLED"));
    }

    boolean eligible(Long orgId, Long userId) {
        return userId != null && !members.resolveMembers(orgId, Set.of(userId), Set.of(), false).isEmpty();
    }

    /** 同一组织的待办一次核验。按席位返回结果，未分配人员的席位仍须改派。 */
    Set<Long> unavailableSeatIds(Long orgId, List<TaskEntity> seats) {
        Set<Long> assignees = new LinkedHashSet<>();
        for (var seat : seats) {
            if (seat.getAssigneeId() != null) {
                assignees.add(seat.getAssigneeId());
            }
        }
        Set<Long> available = assignees.isEmpty() ? Set.of() : Set.copyOf(members.resolveMembers(orgId, assignees, Set.of(), false));
        Set<Long> unavailable = new HashSet<>();
        for (var seat : seats) {
            if (seat.getAssigneeId() == null || !available.contains(seat.getAssigneeId())) {
                unavailable.add(seat.getId());
            }
        }
        return unavailable;
    }

    void suspend(InstanceEntity instance, String reason, Long actor) {
        instance.setStatus("SUSPENDED");
        instance.setReason(reason);
        log(instance, "挂起", reason, null, actor);
    }

    // 已发布的原版服务仍按本轮实际经过的连线交付；带参数的新服务已在节点内执行，不在此处重放。
    String approvedService(InstanceEntity instance, FlowGraph graph) {
        var routes = graph.serviceRoutes();
        if (routes.isEmpty()) {
            return null;
        }
        var route = events.selectOne(new LambdaQueryWrapper<EventEntity>()
                .select(EventEntity::getEdgeId)
                .eq(EventEntity::getInstanceId, instance.getId())
                .in(EventEntity::getEdgeId, routes.keySet()));
        return route == null ? null : routes.get(route.getEdgeId());
    }

    /** 仅在已经按来源、实例顺序加锁后交付结果。任何业务错误均回滚本次交付，之前的票不变。 */
    void end(InstanceEntity instance, WorkflowBusiness.Outcome outcome, Long actor, String reason, String serviceCode) {
        var provider = directory.require(instance.getBusinessType());
        provider.completed(instance.getBusinessId(), instance.getId(), outcome);
        if (outcome == WorkflowBusiness.Outcome.APPROVED && serviceCode != null) {
            String receipt = provider.executeReleasedService(instance.getBusinessId(), instance.getId(), serviceCode, instance.getTriggerId());
            instance.setReceipt(text(receipt, "业务服务回执", 1024));
            log(instance, "业务服务调用成功", null, null, 0L);
        }
        closeTasks(seats(instance));
        instance.setStatus("ENDED");
        instance.setOutcome(outcome.name());
        instance.setReason(reason);
        instance.setPending("");
        String result = switch (outcome) {
            case APPROVED -> "审批通过";
            case REJECTED -> "审批驳回";
            case WITHDRAWN -> "已撤回";
            case TERMINATED -> "已终止";
        };
        log(instance, result, reason, null, actor);
        notifyApplicant(instance, "流程" + result);
    }
}
