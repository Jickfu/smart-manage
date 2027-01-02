package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.service.DeliveryCompiler.Input;
import sm.system.exception.BizException;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowDelivery.Candidate;
import sm.system.workflow.WorkflowInstallation.Plan;
import sm.system.workflow.WorkflowReview;

/** 审核只接收目标管理员的显式意图。解析、校验及方案试算均不签发执行授权，不写入流程定义或启用状态。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkflowReviewService implements WorkflowReview {
    private final DeliveryCompiler compiler;
    private final BindingMapper bindings;
    private final ReleaseMapper releases;
    private final OrgReferenceReader organizations;
    private final UserReferenceReader users;
    private final RoleReferenceReader roles;
    private final OrganizationMemberReader members;

    private record Mapped(Input input, String model, boolean restricted) {
        Flow view(ReviewRoutes routes) {
            var business = input.candidate().business();
            var collections = new TreeMap<String, Map<String, String>>();
            business.detailFields().forEach((key, fields) -> collections.put(key, types(fields)));
            return new Flow(input.code(), business.key(), restricted, model, routes.previous(input.code()), types(business.conditionFields()), collections,
                    input.details(), business.conditionLabels(), business.detailLabels(), business.fieldHints());
        }
    }

    @Override
    public Assessment assess(List<Source> sources, Map<String, Candidate> candidates, Settings settings, Set<String> changedBills, Set<String> affectedRules) {
        var evidence = new ReviewEvidence();
        var details = new ArrayList<String>();
        var issues = new ArrayList<String>();
        var participants = new ReviewParticipants(users, roles);
        var inputs = new LinkedHashMap<String, Input>();
        for (var source : sources) {
            try {
                var input = compiler.parse(source.code(), source.name(), source.version(), source.definition(), candidates, source.baseline());
                participants.collect(input);
                inputs.put(input.code(), input);
            } catch (BizException error) {
                issues.add("流程 " + source.code() + " · " + error.getMsg());
            }
        }
        participants.bind(settings, issues, evidence);
        var mapped = new ArrayList<Mapped>();
        var plans = new LinkedHashMap<String, Plan>();
        var graphs = new HashMap<String, FlowGraph>();
        var approved = new TreeSet<>(settings.authorizations());
        var seats = new ReviewSeats();
        for (var input : inputs.values()) {
            try {
                var checked = compiler.validate(input, participants.unresolved(input.code()));
                var model = FlowRules.write(input.model());
                var business = input.candidate().business();
                boolean restricted = FlowGraph.restricted(model);
                if (restricted && !approved.remove(input.code())) {
                    issues.add("流程 " + input.code() + " · 请明确审核自动执行能力");
                }
                if (checked.graph() != null && participants.resolved(input.code())) {
                    seats.collect(input);
                    graphs.put(input.code(), checked.graph());
                    evidence.add("flow", input.code(), business.revision(), restricted);
                    if (checked.preview().issues().isEmpty()) {
                        plans.put(input.code(), checked.current().plan(input, model, checked.graph().publication(), evidence));
                    }
                    for (var item : input.details()) {
                        evidence.add("dependency", item);
                    }
                }
                checked.preview().issues().forEach(reason -> issues.add("流程 " + input.code() + " · " + reason));
                mapped.add(new Mapped(input, model, restricted));
            } catch (BizException error) {
                issues.add("流程 " + input.code() + " · " + error.getMsg());
            }
        }
        if (!approved.isEmpty()) {
            issues.add("包含未声明的自动执行确认，请核对流程 " + String.join("、", approved));
        }
        // 只有编译出目标版本后才能判定原方案是实际换绑，还是版本和条件均未改变。
        var routes = new ReviewRoutes(organizations, evidence, details, issues);
        if (!candidates.isEmpty()) {
            var local = bindings.selectList(new LambdaQueryWrapper<BindingEntity>().in(BindingEntity::getBusinessType, candidates.keySet()).orderByAsc(BindingEntity::getId));
            var ids = local.stream().map(BindingEntity::getReleaseId).collect(Collectors.toSet());
            routes.existing(local, ids.isEmpty() ? List.of() : releases.selectByIds(ids));
        }
        var affected = changedBills.isEmpty() && affectedRules.isEmpty()
                ? List.<ReleaseMapper.Dependencies>of()
                : bindings.activeDependencies(changedBills, !affectedRules.isEmpty());
        routes.plan(inputs, candidates, settings, affected, changedBills, affectedRules, plans);
        var flows = mapped.stream().map(item -> item.view(routes)).toList();
        var seatDetails = new ArrayList<String>();
        seats.inspect(members, routes.scopes(), routes.orgNames(), settings.samples(), seatDetails, issues, evidence);
        var trials = new ArrayList<Trial>();
        for (var sample : settings.samples()) {
            trials.add(routes.simulate(sample, candidates, graphs, seats, trials.size() + 1));
        }
        return new Assessment(flows, participants.references(), routes.bindings(), routes.orgNames(), participants.applicantNames(), details, seatDetails, trials, issues, evidence.finish(),
                issues.isEmpty() ? List.copyOf(plans.values()) : List.of());
    }

    private static Map<String, String> types(Map<String, FieldType> fields) {
        var result = new TreeMap<String, String>();
        fields.forEach((key, value) -> result.put(key, value.name()));
        return result;
    }
}
