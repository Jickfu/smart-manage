package sm.domain.workflow.process.flow.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowSubmission;

import static sm.domain.workflow.process.flow.service.FlowRules.affected;
import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.matches;
import static sm.domain.workflow.process.flow.service.FlowRules.validate;
import static sm.domain.workflow.process.flow.service.FlowRules.write;

/** 业务单据拥有提交事务，流程提交与单据聚合同成同败。 */
@Service
@RequiredArgsConstructor
public class SubmissionService implements WorkflowSubmission {
    private final InstanceMapper instances;
    private final BindingMapper bindings;
    private final ReleaseMapper releases;
    private final TaskMapper tasks;
    private final CurrentUserContext current;
    private final UserReferenceReader users;
    private final OrgReferenceReader organizations;
    private final BusinessDirectory directory;
    private final ExecutionWriter execution;
    private final OrganizationMemberReader members;

    @Override
    public Map<Long, Progress> currentRounds(String businessType, List<Long> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return Map.of();
        }
        check(instanceIds.size() <= 100, "单次批量查询不超过100条");
        return instances.selectList(new LambdaQueryWrapper<InstanceEntity>()
                .select(InstanceEntity::getId, InstanceEntity::getRound, InstanceEntity::getStatus, InstanceEntity::getOutcome, InstanceEntity::getCurrentNodeName)
                .eq(InstanceEntity::getBusinessType, businessType).in(InstanceEntity::getId, instanceIds))
                .stream().collect(java.util.stream.Collectors.toMap(InstanceEntity::getId,
                        row -> new Progress(row.getRound(), row.getOutcome() == null ? row.getStatus() : row.getOutcome(), row.getCurrentNodeName())));
    }

    @Override
    public Receipt findSubmission(UUID requestId, String requestDigest) {
        check(requestId != null && requestDigest != null, "提交凭证不能为空");
        var previous = instances.selectOne(new LambdaQueryWrapper<InstanceEntity>()
                .eq(InstanceEntity::getSubmitterId, current.getUserId()).eq(InstanceEntity::getRequestId, requestId.toString()));
        if (previous == null) {
            return null;
        }
        check(previous.getDigest().equals(requestDigest), "请求号已用于其他提交内容");
        return new Receipt(previous.getBusinessType(), previous.getBusinessId(), previous.getId());
    }

    @Override
    public Long submit(Command command) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("提交必须参与单据事务");
        }
        var receipt = findSubmission(command.requestId(), command.requestDigest());
        if (receipt != null) {
            check(receipt.businessType().equals(command.businessType()) && receipt.businessId().equals(command.businessId()), "不能重用其他单据的提交号");
            return receipt.instanceId();
        }
        // 先等候同一业务的切换完成，再一起读取单据目录、启用方案与授权，实例一旦创建只使用原发布快照。
        bindings.shareBusiness(command.businessType());
        var provider = directory.require(command.businessType());
        var previous = instances.selectOne(business(command.businessType(), command.businessId()).orderByDesc(InstanceEntity::getRound).last("LIMIT 1"));
        check(previous == null || "ENDED".equals(previous.getStatus()), "该单据已经在审批中");
        var org = organizations.requireAvailable(command.orgId());
        // 暂存后申请人可能已经调离原组织。新轮次不能让申请人一提交就失去查阅和撤回权。
        check(execution.eligible(org.id(), command.applicantId()), "申请人已不在单据组织有效任职，请核实组织和任职后再提交");
        var choice = match(provider, org.id(), command.variables());
        var release = DesignService.require(releases.selectOne(new LambdaQueryWrapper<ReleaseEntity>()
                .eq(ReleaseEntity::getId, choice.getReleaseId()).last("FOR SHARE")));
        FlowPrivilegeService.requireAuthorized(release);
        check(release.getBusinessType().equals(command.businessType()), "方案绑定的单据类型无效");
        var graph = FlowGraph.released(provider, release.getModel(), directory::require);
        var instance = new InstanceEntity();
        instance.setBusinessType(command.businessType());
        instance.setBusinessId(command.businessId());
        instance.setOrgId(org.id());
        instance.setApplicantId(command.applicantId());
        instance.setApplicantName(users.requireEnabled(command.applicantId()).name());
        instance.setNumber(command.number());
        instance.setSubmitterId(current.getUserId());
        instance.setTriggerId(current.getUserId());
        instance.setRound(previous == null ? 1 : previous.getRound() + 1);
        instance.setRequestId(command.requestId().toString());
        instance.setDigest(command.requestDigest());
        instance.setSnapshot(command.snapshot());
        instance.setVariables(write(graph.initialSubmission(provider, command.businessId(), command.variables())));
        instance.setReleaseId(release.getId());
        instance.setDefinitionId(release.getDefinitionId());
        instance.setDefinitionName(release.getName());
        instance.setPublishedVersion(release.getPublishedVersion());
        instance.setBindingId(choice.getId());
        instance.setBindingRevision(write(Map.of("name", choice.getName(), "version", choice.getVersion(), "priority", choice.getPriority(),
                "condition", Objects.toString(choice.getCondition(), ""), "org", org.numberPath(), "includeChildren", choice.getIncludeChildren(), "rootOrgId", Objects.toString(choice.getOrgId(), ""))));
        instance.setCurrentNodeId(graph.start());
        instance.setCurrentNodeName(graph.node(graph.start()).path("name").asText());
        instance.setStatus("RUNNING");
        instance.setPending("ENTER");
        instance.setVersion(0);
        instance.setCreateTime(LocalDateTime.now());
        instance.setUpdateTime(instance.getCreateTime());
        affected(instances.insert(instance));
        execution.log(instance, "提交", null, null, current.getUserId());
        return instance.getId();
    }

    static boolean covers(BindingEntity item, Long orgId, OrgReferenceReader organizations) {
        return item.getOrgId() == null || item.getOrgId().equals(orgId)
                || item.getIncludeChildren() && organizations.requireScopeIds(item.getOrgId(), true).contains(orgId);
    }

    /** 已核实的当前任职无需二次查询。未指定任职的配置检查、上线检查须逐一核验方案组织。 */
    static void requireActiveOrganization(BindingEntity item, Long orgId, OrgReferenceReader organizations) {
        if (item.getOrgId() != null && !item.getOrgId().equals(orgId)) {
            organizations.requireAvailable(item.getOrgId());
        }
    }

    /** 实际提交与静态检查都按当前启用方案的优先级从高到低匹配。 */
    static List<BindingEntity> active(BindingMapper bindings, String business) {
        return bindings.selectList(new LambdaQueryWrapper<BindingEntity>().eq(BindingEntity::getBusinessType, business)
                .eq(BindingEntity::getEnabled, true).orderByDesc(BindingEntity::getPriority));
    }

    /** 仅使用接入方声明的业务字段。模拟与实际提交共用选择规则，不触发审批和服务。 */
    BindingEntity match(WorkflowBusiness provider, Long orgId, Map<String, ?> variables) {
        // 一条查询读取全部启用修订。后续保存固定修订和发布版本，切换方案不会影响本轮。
        var active = active(bindings, provider.key());
        check(!active.isEmpty(), "未启用审批方案，请先暂存并联系流程管理员");
        return choose(highest(active, item -> {
            if (!covers(item, orgId, organizations)) {
                return false;
            }
            if (!starts(item, provider, variables)) {
                return false;
            }
            // 停用上级不影响有效子组织。不满足启动条件的方案不得阻断其他审批，真正命中时仍须核验上级。
            requireActiveOrganization(item, orgId, organizations);
            return true;
        }));
    }

    /** 审核时组织覆盖范围已按本次快照校验。自动检测和手工样例只需再匹配启动条件。 */
    static List<BindingEntity> highest(List<BindingEntity> scoped, WorkflowBusiness provider, Map<String, ?> variables) {
        return highest(scoped, item -> starts(item, provider, variables));
    }

    private static boolean starts(BindingEntity item, WorkflowBusiness provider, Map<String, ?> variables) {
        if (item.getCondition() == null || item.getCondition().isBlank()) {
            return true;
        }
        var condition = FlowRules.readCondition(item.getCondition());
        validate(condition, provider.conditionFields(), provider.detailFields(), 0);
        return matches(condition, provider.conditionFields(), provider.detailFields(), variables);
    }

    /** 已按优先级降序加载，命中后只继续检查同档冲突，低优先级方案不能阻断本次提交。 */
    private static List<BindingEntity> highest(List<BindingEntity> active, Predicate<BindingEntity> eligible) {
        var matches = new ArrayList<BindingEntity>();
        for (var item : active) {
            if (!matches.isEmpty() && item.getPriority() < matches.getFirst().getPriority()) {
                break;
            }
            if (eligible.test(item)) {
                matches.add(item);
            }
        }
        return matches;
    }

    static BindingEntity choose(List<BindingEntity> matches) {
        check(!matches.isEmpty(), "该组织及启动条件没有匹配的审批方案，请暂存并联系管理员");
        int highest = matches.stream().mapToInt(BindingEntity::getPriority).max().orElseThrow();
        var winners = matches.stream().filter(item -> item.getPriority() == highest).toList();
        check(winners.size() == 1, "审批方案冲突，存在多个相同最高优先级的方案，请联系管理员");
        return winners.getFirst();
    }

    private LambdaQueryWrapper<InstanceEntity> business(String type, Long id) {
        return new LambdaQueryWrapper<InstanceEntity>().eq(InstanceEntity::getBusinessType, type).eq(InstanceEntity::getBusinessId, id);
    }

    @Override
    public List<Round> listBusinessRounds(String type, Long id) {
        return instances.selectList(business(type, id)
                .select(InstanceEntity::getId, InstanceEntity::getDefinitionId, InstanceEntity::getOutcome, InstanceEntity::getStatus, InstanceEntity::getCurrentNodeName, InstanceEntity::getCreateTime)
                .orderByDesc(InstanceEntity::getRound)).stream().map(row -> new Round(row.getId(), row.getDefinitionId(), row.getOutcome() != null ? row.getOutcome() : row.getStatus(), !"ENDED".equals(row.getStatus()), row.getCurrentNodeName(), row.getCreateTime())).toList();
    }

    @Override
    public boolean canReadAny(String type, Long id, List<Long> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return false;
        }
        Long actor = current.getUserId();
        var orgIds = members.availableOrgIds(actor);
        return !orgIds.isEmpty() && instances.participatesInAny(type, id, instanceIds, orgIds, actor);
    }

    boolean participates(InstanceEntity instance) {
        Long actor = current.getUserId();
        if (!execution.eligible(instance.getOrgId(), actor)) {
            return false;
        }
        return actor.equals(instance.getApplicantId()) || actor.equals(instance.getSubmitterId()) ||
                tasks.exists(new LambdaQueryWrapper<TaskEntity>().eq(TaskEntity::getInstanceId, instance.getId())
                        .eq(TaskEntity::getAssigneeId, actor).ne(TaskEntity::getStatus, "CANCELLED"));
    }

    @Override
    public String snapshot(String type, Long id, Long instanceId) {
        var instance = DesignService.require(instances.selectOne(business(type, id).eq(InstanceEntity::getId, instanceId)));
        if (!participates(instance)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR);
        }
        return instance.getSnapshot();
    }
}
