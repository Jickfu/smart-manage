package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.workflow.process.flow.converter.FlowConverter;
import sm.domain.workflow.process.flow.mapper.EventMapper;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.mapper.NoticeMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.EventEntity;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.NoticeEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.domain.workflow.process.flow.model.form.FlowPageForm;
import sm.domain.workflow.process.flow.model.form.InterventionForm;
import sm.domain.workflow.process.flow.model.form.TaskCompleteForm;
import sm.domain.workflow.process.flow.model.form.TaskReassignForm;
import sm.domain.workflow.process.flow.model.form.WithdrawForm;
import sm.domain.workflow.process.flow.model.vo.EventVO;
import sm.domain.workflow.process.flow.model.vo.InstanceDetailVO;
import sm.domain.workflow.process.flow.model.vo.InstanceVO;
import sm.domain.workflow.process.flow.model.vo.NoticeVO;
import sm.domain.workflow.process.flow.model.vo.TaskVO;
import sm.domain.workflow.process.flow.model.vo.WorkflowDocumentVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;

import static sm.domain.workflow.process.flow.service.DesignService.hasKeyword;
import static sm.domain.workflow.process.flow.service.DesignService.pageData;
import static sm.domain.workflow.process.flow.service.DesignService.require;
import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.write;

@Service
@RequiredArgsConstructor
public class RuntimeService {
    private final CurrentUserContext current;
    private final InstanceMapper instances;
    private final EventMapper events;
    private final TaskMapper tasks;
    private final ReleaseMapper releases;
    private final FlowConverter converter;
    private final SubmissionService submissions;
    private final RuntimeTxService commands;
    private final NoticeMapper notices;
    private final OrganizationMemberReader members;
    private final BusinessDirectory businesses;
    private final PlatformTransactionManager transactions;

    // 不同组织可能重号。类型和 ID 必须成对匹配，再与提交编号等关键词取并集，统一按工作流权限分页。
    private <Row> void orCurrentNumber(LambdaQueryWrapper<Row> group, String number, SFunction<Row, String> type, SFunction<Row, Long> id) {
        int remaining = 1000;
        for (var provider : businesses.numberProviders()) {
            var ids = provider.findVisibleIdsByNumber(number, remaining + 1);
            check(ids.size() <= remaining, "同编号的来源单据过多，请缩小可见组织范围后再查询");
            if (!ids.isEmpty()) {
                group.or(match -> match.eq(type, provider.key()).in(id, ids));
                remaining -= ids.size();
            }
        }
    }

    private <Row, View extends WorkflowDocumentVO> PageData<View> assemblePage(Page<Row> page, Function<Row, View> convert) {
        var result = pageData(page, convert);
        assembleNumbers(result.getRecords());
        return result;
    }

    private void assembleNumbers(List<? extends WorkflowDocumentVO> rows) {
        // 每页按单据类型批量读取。未装配提供方或不可见时只保留本轮已经授权的历史编号。
        var byType = rows.stream().collect(Collectors.groupingBy(WorkflowDocumentVO::getBusinessType));
        byType.forEach((type, documents) -> businesses.numberProvider(type).ifPresent(provider -> assembleNumbers(provider, documents)));
    }

    private static void assembleNumbers(WorkflowBusiness provider, List<? extends WorkflowDocumentVO> documents) {
        var ids = documents.stream().map(WorkflowDocumentVO::getBusinessId).collect(Collectors.toSet());
        var numbers = provider.visibleNumbers(ids);
        for (var document : documents) {
            String number = numbers.get(document.getBusinessId());
            if (number != null && !number.equals(document.getNumber())) {
                document.setCurrentNumber(number);
            }
        }
    }

    @BizLog(value = "重试工作流消息", recordRequest = false)
    public void retry(InterventionForm form) {
        commands.retry(form);
    }

    public PageData<NoticeVO> notices(FlowPageForm form) {
        var query = new LambdaQueryWrapper<NoticeEntity>();
        if (!current.isAdministrator()) {
            query.eq(NoticeEntity::getOrgId, current.getOrgId());
        }
        if (hasKeyword(form)) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().strip());
            query.and(group -> {
                group.like(NoticeEntity::getNumber, keyword).or().like(NoticeEntity::getRecipientName, keyword);
                orCurrentNumber(group, form.getKeyword().strip(), NoticeEntity::getBusinessType, NoticeEntity::getBusinessId);
            });
        }
        ListQueryUtil.apply(query, form, Map.of("number", ListQueryUtil.string(NoticeEntity::getNumber, true), "recipientName", ListQueryUtil.string(NoticeEntity::getRecipientName, true),
                "status", ListQueryUtil.enumeration(NoticeEntity::getStatus, true), "createTime", ListQueryUtil.dateTime(NoticeEntity::getCreateTime, true)));
        return assemblePage(notices.selectPage(new Page<NoticeEntity>(form.getPageNum(), form.getPageSize()), query.orderByDesc(NoticeEntity::getId)), converter::toNotice);
    }

    public PageData<InstanceVO> instances(FlowPageForm form) {
        return listInstances(form, false);
    }

    public PageData<InstanceVO> history(FlowPageForm form) {
        return listInstances(form, true);
    }

    private PageData<InstanceVO> listInstances(FlowPageForm form, boolean ended) {
        var query = instanceQuery(form);
        if (!current.isAdministrator()) {
            query.eq(InstanceEntity::getOrgId, current.getOrgId());
        }
        if (ended) {
            query.eq(InstanceEntity::getStatus, "ENDED");
        } else {
            query.ne(InstanceEntity::getStatus, "ENDED");
        }
        return assemblePage(instances.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), query), converter::toInstance);
    }

    private LambdaQueryWrapper<InstanceEntity> instanceQuery(FlowPageForm form) {
        // 实例目录、历史和“我发起的”不加载每轮业务材料和运行输入。
        var omitted = Set.of("snapshot", "variables", "bindingRevision", "requestId", "digest");
        var query = new LambdaQueryWrapper<InstanceEntity>().select(InstanceEntity.class, field -> !omitted.contains(field.getProperty()));
        if (hasKeyword(form)) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().strip());
            query.and(group -> {
                group.like(InstanceEntity::getNumber, keyword).or().like(InstanceEntity::getDefinitionName, keyword).or().like(InstanceEntity::getApplicantName, keyword);
                orCurrentNumber(group, form.getKeyword().strip(), InstanceEntity::getBusinessType, InstanceEntity::getBusinessId);
            });
        }
        ListQueryUtil.apply(query, form, Map.of("number", ListQueryUtil.string(InstanceEntity::getNumber, true), "definitionName", ListQueryUtil.string(InstanceEntity::getDefinitionName, true),
                "status", ListQueryUtil.enumeration(InstanceEntity::getStatus, true), "createTime", ListQueryUtil.dateTime(InstanceEntity::getCreateTime, true),
                "applicantName", ListQueryUtil.string(InstanceEntity::getApplicantName, true), "outcome", ListQueryUtil.enumeration(InstanceEntity::getOutcome, true)));
        return query.orderByDesc(InstanceEntity::getId);
    }

    public PageData<TaskVO> monitor(FlowPageForm form) {
        return listTasks(form, false);
    }

    public PageData<TaskVO> personal(FlowPageForm form) {
        if ("STARTED".equals(form.getTab())) {
            var organizations = members.availableOrgIds(current.getUserId());
            if (organizations.isEmpty()) {
                return PageData.of(0, form.getPageNum(), form.getPageSize(), java.util.List.of());
            }
            var query = instanceQuery(form).eq(InstanceEntity::getSubmitterId, current.getUserId()).in(InstanceEntity::getOrgId, organizations);
            return assemblePage(instances.selectPage(new Page<InstanceEntity>(form.getPageNum(), form.getPageSize()), query), this::assembleStarted);
        }
        return listTasks(form, true);
    }

    private TaskVO assembleStarted(InstanceEntity instance) {
        var view = new TaskVO();
        view.setId(instance.getId());
        view.setInstanceId(instance.getId());
        view.setNumber(instance.getNumber());
        view.setBusinessType(instance.getBusinessType());
        view.setBusinessId(instance.getBusinessId());
        view.setOrgId(instance.getOrgId());
        view.setNodeId(instance.getCurrentNodeId());
        view.setNodeName(instance.getCurrentNodeName());
        view.setApplicantName(instance.getApplicantName());
        view.setStatus("ENDED".equals(instance.getStatus()) ? "DONE" : "TODO");
        view.setCreateTime(instance.getCreateTime());
        view.setVersion(instance.getVersion());
        return view;
    }

    private PageData<TaskVO> listTasks(FlowPageForm form, boolean personal) {
        var query = new LambdaQueryWrapper<TaskEntity>();
        if (hasKeyword(form)) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().strip());
            query.and(group -> {
                group.like(TaskEntity::getNumber, keyword).or().like(TaskEntity::getNodeName, keyword).or().like(TaskEntity::getApplicantName, keyword);
                orCurrentNumber(group, form.getKeyword().strip(), TaskEntity::getBusinessType, TaskEntity::getBusinessId);
            });
        }
        if (personal) {
            check("TODO".equals(form.getTab()) || "DONE".equals(form.getTab()), "未知的任务类型");
            var organizations = members.availableOrgIds(current.getUserId());
            if (organizations.isEmpty()) {
                return PageData.of(0, form.getPageNum(), form.getPageSize(), java.util.List.of());
            }
            query.eq(TaskEntity::getAssigneeId, current.getUserId()).eq(TaskEntity::getStatus, form.getTab()).in(TaskEntity::getOrgId, organizations);
        } else if (!current.isAdministrator()) {
            query.eq(TaskEntity::getOrgId, current.getOrgId());
        }
        ListQueryUtil.apply(query, form, Map.of("number", ListQueryUtil.string(TaskEntity::getNumber, true), "nodeName", ListQueryUtil.string(TaskEntity::getNodeName, true),
                "status", ListQueryUtil.enumeration(TaskEntity::getStatus, true), "createTime", ListQueryUtil.dateTime(TaskEntity::getCreateTime, true),
                "applicantName", ListQueryUtil.string(TaskEntity::getApplicantName, true), "assigneeName", ListQueryUtil.string(TaskEntity::getAssigneeName, true)));
        var page = tasks.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), query.orderByDesc(TaskEntity::getId));
        return assemblePage(page, task -> {
            var view = converter.toTask(task);
            if (!personal) {
                view.setOpinion(null);
            }
            return view;
        });
    }

    public PageData<EventVO> logs(FlowPageForm form) {
        var query = new LambdaQueryWrapper<EventEntity>();
        if (!current.isAdministrator()) {
            query.eq(EventEntity::getOrgId, current.getOrgId());
        }
        query.eq(form.getInstanceId() != null, EventEntity::getInstanceId, form.getInstanceId());
        if (hasKeyword(form)) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().strip());
            query.and(group -> {
                group.like(EventEntity::getNumber, keyword).or().like(EventEntity::getNodeName, keyword).or().like(EventEntity::getActorName, keyword);
                orCurrentNumber(group, form.getKeyword().strip(), EventEntity::getBusinessType, EventEntity::getBusinessId);
            });
        }
        ListQueryUtil.apply(query, form, Map.of("number", ListQueryUtil.string(EventEntity::getNumber, true), "actorName", ListQueryUtil.string(EventEntity::getActorName, true),
                "nodeName", ListQueryUtil.string(EventEntity::getNodeName, true), "createTime", ListQueryUtil.dateTime(EventEntity::getCreateTime, true)));
        return assemblePage(events.selectPage(new Page<EventEntity>(form.getPageNum(), form.getPageSize()), query.orderByDesc(EventEntity::getId)), event -> {
            var view = converter.toEvent(event);
            view.setOpinion(null);
            return view;
        });
    }

    public InstanceDetailVO detail(Long id) {
        return readDetail(id, false);
    }

    public InstanceDetailVO personalDetail(Long id) {
        return readDetail(id, true);
    }

    private InstanceDetailVO readDetail(Long id, boolean personal) {
        // 参与资格、任务和意见必须来自同一快照，避免改派前的资格读到改派后的记录。
        var snapshot = new TransactionTemplate(transactions);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return snapshot.execute(status -> {
            var instance = require(instances.selectById(id));
            if (personal) {
                if (!submissions.participates(instance)) {
                    throw new BizException(ResultEnum.PERMISSION_ERROR);
                }
                return assemble(instance, true, true);
            }
            boolean administrator = current.isAdministrator();
            if (!administrator && !current.getOrgId().equals(instance.getOrgId())) {
                throw new BizException(ResultEnum.PERMISSION_ERROR);
            }
            // 管理视图隐藏任务意见，仅管理员可在流转日志查看意见。
            return assemble(instance, false, administrator);
        });
    }

    private InstanceDetailVO assemble(InstanceEntity instance, boolean personal, boolean canReadEventOpinions) {
        var detail = converter.toDetail(instance);
        // 管理详情只取启动时的修订号，不能回查当前方案或下发完整的条件快照。
        if (!personal) {
            detail.setBindingRevision(FlowRules.read(instance.getBindingRevision()).required("version").intValue());
        }
        Long actor = current.getUserId();
        var model = FlowGraph.readModel(require(releases.selectById(instance.getReleaseId())).getModel());
        // 旧版个人审批需要回查视图键。已冻结视图或仅查看管理详情时，只查询可能改号的单据。
        var business = personal && !model.has("approvalViewKey")
                ? businesses.find(instance.getBusinessType())
                : businesses.numberProvider(instance.getBusinessType());
        business.ifPresent(provider -> assembleNumbers(provider, List.of(detail)));
        if (personal) {
            // 当前目录可能已经停用。历史发布版本尚未保存视图键时，沿用原有提供方的只读视图。
            detail.setApprovalViewKey(model.has("approvalViewKey")
                    ? model.path("approvalViewKey").textValue()
                    : business.map(WorkflowBusiness::approvalViewKey).orElse(null));
        }
        // 轨迹只需要布局与可见标签。排除脚本、候选人配置、条件值和消息模板。
        for (var node : model.path("nodes")) {
            ((ObjectNode) node).retain("id", "name", "type", "x", "y");
        }
        for (var edge : model.path("edges")) {
            ((ObjectNode) edge).retain("id", "source", "target", "label", "priority", "isDefault", "vertices", "sourcePort", "targetPort");
        }
        model.retain("schemaVersion", "nodes", "edges");
        detail.setModel(write(model));
        var taskRows = tasks.selectList(new LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getInstanceId, instance.getId()).orderByAsc(TaskEntity::getId));
        detail.setTasks(taskRows.stream().map(row -> {
            var view = converter.toTask(row);
            if (!personal) {
                view.setOpinion(null);
            }
            return view;
        }).toList());
        detail.setLogs(events.selectList(new LambdaQueryWrapper<EventEntity>().eq(EventEntity::getInstanceId, instance.getId()).orderByAsc(EventEntity::getId))
                .stream().map(row -> {
                    var view = converter.toEvent(row);
                    if (!canReadEventOpinions) {
                        view.setOpinion(null);
                    }
                    return view;
                }).toList());
        if (personal && "RUNNING".equals(instance.getStatus())) {
            detail.setMyTaskId(taskRows.stream().filter(row -> actor.equals(row.getAssigneeId()) && "TODO".equals(row.getStatus())).map(TaskEntity::getId).findFirst().orElse(null));
        }
        detail.setCanWithdraw(personal && actor.equals(instance.getApplicantId()) && !"ENDED".equals(instance.getStatus()) &&
                taskRows.stream().noneMatch(row -> "approval".equals(row.getNodeType()) && "DONE".equals(row.getStatus())));
        return detail;
    }

    @BizLog(value = "处理流程任务", recordRequest = false)
    public void complete(TaskCompleteForm form) {
        commands.complete(form);
    }

    @BizLog(value = "撤回申请", recordRequest = false)
    public void withdraw(WithdrawForm form) {
        commands.withdraw(form);
    }

    @BizLog(value = "挂起流程", recordRequest = false)
    public void suspend(InterventionForm form) {
        commands.manage(form, "suspend");
    }

    @BizLog(value = "恢复流程", recordRequest = false)
    public void resume(InterventionForm form) {
        commands.manage(form, "resume");
    }

    @BizLog(value = "终止流程", recordRequest = false)
    public void terminate(InterventionForm form) {
        commands.manage(form, "terminate");
    }

    @BizLog(value = "改派任务", recordRequest = false)
    public void reassign(TaskReassignForm form) {
        commands.reassign(form);
    }
}
