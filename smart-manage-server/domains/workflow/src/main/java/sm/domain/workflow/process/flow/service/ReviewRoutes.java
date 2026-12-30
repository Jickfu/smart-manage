package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;

import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper.Dependencies;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.service.DeliveryCompiler.Input;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowDelivery.Candidate;
import sm.system.workflow.WorkflowInstallation.Plan;
import sm.system.workflow.WorkflowReview.LocalRoute;
import sm.system.workflow.WorkflowReview.Previous;
import sm.system.workflow.WorkflowReview.Route;
import sm.system.workflow.WorkflowReview.Sample;
import sm.system.workflow.WorkflowReview.Settings;
import sm.system.workflow.WorkflowReview.Trial;

import static sm.domain.workflow.process.flow.service.FlowRules.check;

/** 每次审核独立构建拟启用的方案集合，保留未明确换绑的现场方案。只在内存创建临时匹配项。 */
final class ReviewRoutes {
    private record Choice(BindingEntity item, String code, ReleaseEntity previous, Set<Long> scope) {
    }

    private final OrgReferenceReader organizations;
    private final ReviewEvidence evidence;
    private final List<String> details;
    private final List<String> issues;
    private final Map<Long, OrgReference> available = new TreeMap<>();
    private final Map<Long, String> orgNames = new TreeMap<>();
    private final Map<Long, Set<Long>> descendants = new HashMap<>();
    private final Map<Long, BindingEntity> local = new LinkedHashMap<>();
    private final Map<Long, ReleaseEntity> releases = new HashMap<>();
    private final List<LocalRoute> bindings = new ArrayList<>();
    private final Map<String, Map<Long, List<String>>> previousBindings = new HashMap<>();
    private final Map<String, Set<Long>> scopes = new HashMap<>();
    private final Map<String, List<Choice>> choices = new HashMap<>();
    private final Set<Long> replaced = new HashSet<>();

    ReviewRoutes(OrgReferenceReader organizations, ReviewEvidence evidence, List<String> details, List<String> issues) {
        this.organizations = organizations;
        this.evidence = evidence;
        this.details = details;
        this.issues = issues;
        for (var org : organizations.findAll()) {
            if (org.enabled() && !org.archived()) {
                available.put(org.id(), org);
            }
        }
    }

    void existing(List<BindingEntity> entries, List<ReleaseEntity> versions) {
        versions.forEach(release -> releases.put(release.getId(), release));
        for (var item : entries) {
            var version = releases.get(item.getReleaseId());
            if (version == null) {
                issues.add(item.getName() + " · 目标方案关联的发布版本已不存在");
                continue;
            }
            local.put(item.getId(), item);
            var route = new Route(version.getCode(), item.getName(), item.getOrgId() == null ? "ALL" : "ORG", item.getOrgId(),
                    item.getIncludeChildren(), item.getPriority(), item.getCondition(), item.getId(), item.getVersion());
            bindings.add(new LocalRoute(route, item.getEnabled(), item.getPublishedVersion(), item.getBusinessType()));
            if (item.getOrgId() != null) {
                orgNames.put(item.getOrgId(), item.getOrgName());
            }
        }
    }

    private Set<Long> scope(BindingEntity item) {
        var orgId = item.getOrgId();
        if (orgId == null) {
            return available.keySet();
        }
        check(available.containsKey(orgId), "组织不存在、已停用或封存");
        if (!item.getIncludeChildren()) {
            return Set.of(orgId);
        }
        return descendants.computeIfAbsent(orgId, root -> {
            var result = new TreeSet<>(organizations.requireScopeIds(root, true));
            result.retainAll(available.keySet());
            return result;
        });
    }

    /** 发布版本由调用方核对。审核和执行用同一条件判断是否需要增加方案修订。 */
    static boolean unchanged(BindingEntity item, Route route) {
        return item.getName().equals(route.name().trim()) && Objects.equals(item.getOrgId(), route.orgId())
                && item.getIncludeChildren() == route.includeChildren() && item.getPriority().equals(route.priority())
                && Objects.equals(condition(item.getCondition()), condition(route.condition()));
    }

    private static JsonNode condition(String value) {
        return value == null || value.isBlank() ? null : FlowRules.readCondition(value);
    }

    private void propose(Route route, Map<String, Input> inputs, Map<String, Plan> plans) {
        Input input = route.flow() == null ? null : inputs.get(route.flow());
        check(input != null, "请选择包内流程");
        var provider = input.candidate().business();
        var item = new BindingEntity();
        item.setBusinessType(input.business());
        item.setName(FlowRules.text(route.name(), "方案名称", 120));
        check(route.priority() != null, "请填写方案优先级");
        item.setPriority(route.priority());
        check("ORG".equals(route.scope()) && route.orgId() != null
                || "ALL".equals(route.scope()) && route.orgId() == null && !route.includeChildren(), "请明确选择指定组织或全部组织");
        item.setOrgId(route.orgId());
        item.setIncludeChildren(route.includeChildren());
        item.setCondition(FlowRules.editableCondition(route.condition()));
        validateCondition(item, provider);
        var covered = scope(item);
        check(!covered.isEmpty(), "没有有效组织");
        var plan = plans.get(input.code());
        String description = "新建并启用";
        String difference = "";
        if (route.bindingId() != null) {
            var previous = local.get(route.bindingId());
            check(previous != null && previous.getBusinessType().equals(input.business()), "待切换方案不存在或属于其他单据");
            check(previous.getVersion().equals(route.bindingVersion()), "待切换方案的修订已变化，请重新核对");
            check(replaced.add(previous.getId()), "同一现场方案不能重复切换");
            var release = releases.get(previous.getReleaseId());
            previousBindings.computeIfAbsent(input.code(), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(release.getId(), ignored -> new ArrayList<>()).add(previous.getName());
            if (plan != null && release.getCode().equals(plan.code()) && release.getPublishedVersion() == plan.version() && unchanged(previous, route)) {
                description = previous.getEnabled() ? "保持启用" : "启用";
            } else {
                description = (previous.getEnabled() ? "停用并切换" : "切换并启用") + "「" + previous.getName() + "」" + release.getCode() + " V" + release.getPublishedVersion()
                        + " · 优先级 " + previous.getPriority() + " → " + item.getPriority()
                        + (Objects.equals(condition(previous.getCondition()), condition(item.getCondition())) ? " · 保留启动条件" : " · 修改启动条件");
            }
            if (previous.getEnabled()) {
                var original = scope(previous);
                var added = new TreeSet<>(covered);
                added.removeAll(original);
                var removed = new TreeSet<>(original);
                removed.removeAll(covered);
                difference = (added.isEmpty() ? "" : " · 新增覆盖 " + describe(added))
                        + (removed.isEmpty() ? "" : " · 移除覆盖 " + describe(removed));
                evidence.add("originalScope", previous.getId(), original);
            }
        } else {
            check(route.bindingVersion() == null, "新增方案不应指定现场修订");
        }
        scopes.computeIfAbsent(input.code(), ignored -> new TreeSet<>()).addAll(covered);
        choices.computeIfAbsent(input.business(), ignored -> new ArrayList<>()).add(new Choice(item, input.code(), null, covered));
        var range = item.getOrgId() == null ? "全部组织" : item.getIncludeChildren() ? "指定组织及下级" : "指定组织";
        String target = input.code() + (plan == null ? "" : " V" + plan.version());
        details.add(description + " · " + item.getName() + " → " + target + " · " + range + "（" + covered.size() + "）" + describe(covered) + difference);
    }

    private static void validateCondition(BindingEntity item, WorkflowBusiness provider) {
        if (item.getCondition() != null && !item.getCondition().isBlank()) {
            FlowRules.validate(FlowRules.readCondition(item.getCondition()), provider.conditionFields(), provider.detailFields(), 0);
        }
    }

    private String describe(Set<Long> ids) {
        return ids.stream().map(id -> available.get(id).namePath()).collect(Collectors.joining("、"));
    }

    void plan(Map<String, Input> inputs, Map<String, Candidate> candidates, Settings settings, List<Dependencies> dependencies,
            Set<String> changed, Set<String> affected, Map<String, Plan> plans) {
        int index = 0;
        for (Route route : settings.routes()) {
            index++;
            try {
                propose(route, inputs, plans);
            } catch (BizException error) {
                issues.add("适用方案 " + index + " · " + error.getMsg());
            }
        }
        for (var dependency : dependencies) {
            if (!replaced.contains(dependency.bindingId()) && (changed.contains(dependency.business()) || WorkflowDeliveryService.rules(dependency).stream().anyMatch(affected::contains))) {
                issues.add("受影响的启用方案「" + dependency.name() + "」未纳入切换，请复核或先停用");
            }
        }
        for (var business : new TreeSet<>(candidates.keySet())) {
            if (!choices.containsKey(business)) {
                issues.add(business + " · 必审单据至少需要一条明确范围的候选适用方案");
            }
        }
        var touched = new TreeSet<Long>();
        for (var previous : local.values()) {
            if (!previous.getEnabled() && !replaced.contains(previous.getId())) {
                continue;
            }
            var release = releases.get(previous.getReleaseId());
            evidence.add("binding", previous.getId(), previous.getVersion(), previous.getEnabled(), release.getId(), release.getVersion(), release.getAutomationAuthorized());
            if (replaced.contains(previous.getId())) {
                continue;
            }
            try {
                FlowPrivilegeService.requireAuthorized(release);
                validateCondition(previous, candidates.get(previous.getBusinessType()).business());
                var covered = scope(previous);
                choices.computeIfAbsent(previous.getBusinessType(), ignored -> new ArrayList<>()).add(new Choice(previous, release.getCode(), release, covered));
                details.add("保持启用 · " + previous.getName() + " · " + release.getCode() + " V" + release.getPublishedVersion());
            } catch (BizException failure) {
                issues.add(previous.getName() + " · 现场方案仍启用，" + failure.getMsg());
            }
        }
        for (var entry : new TreeMap<>(choices).entrySet()) {
            var group = entry.getValue();
            group.sort(Comparator.comparingInt((Choice option) -> option.item().getPriority()).reversed());
            group.forEach(option -> touched.addAll(option.scope()));
            conflicts(candidates.get(entry.getKey()).business(), group);
        }
        for (var sample : settings.samples()) {
            if (sample.orgId() != null && available.containsKey(sample.orgId())) {
                touched.add(sample.orgId());
            }
        }
        for (var orgId : touched) {
            var org = available.get(orgId);
            orgNames.put(orgId, org.namePath());
            evidence.add("organization", org);
        }
    }

    // 一组覆盖范围相同的方案只试算一次。组织过滤后的条件和最高优先级判定与真正提交共用。
    private void conflicts(WorkflowBusiness business, List<Choice> group) {
        var organizationsInUse = new TreeSet<Long>();
        group.forEach(choice -> organizationsInUse.addAll(choice.scope()));
        var checked = new HashMap<List<BindingEntity>, String>();
        for (var orgId : organizationsInUse) {
            var scoped = scoped(group, orgId);
            String conflict = checked.computeIfAbsent(scoped, active -> ReviewConflicts.find(business, active));
            if (!conflict.isEmpty()) {
                issues.add(business.key() + " · " + available.get(orgId).namePath() + " · " + conflict);
            }
        }
    }

    private static List<BindingEntity> scoped(List<Choice> group, Long orgId) {
        return group.stream().filter(choice -> choice.scope().contains(orgId)).map(Choice::item).toList();
    }

    Trial simulate(Sample sample, Map<String, Candidate> candidates, Map<String, FlowGraph> graphs, ReviewSeats seats, int index) {
        String label = "样例 " + index;
        var notes = new ArrayList<String>();
        try {
            check(sample.business() != null && candidates.containsKey(sample.business()), "请选择试算的审批单据");
            check(sample.orgId() != null && available.containsKey(sample.orgId()), "请选择有效的试算组织");
            var provider = candidates.get(sample.business()).business();
            var examples = sample.variables() == null ? Map.<String, String>of() : sample.variables();
            check(examples.keySet().stream().allMatch(key -> provider.conditionFields().containsKey(key) || provider.detailFields().containsKey(key)), "请使用当前单据已声明的字段");
            seats.applicant(sample);
            var group = choices.getOrDefault(sample.business(), List.of());
            var hit = SubmissionService.choose(SubmissionService.highest(scoped(group, sample.orgId()), provider, examples));
            var chosen = group.stream().filter(choice -> choice.item() == hit).findFirst().orElseThrow();
            String match = label + " · " + orgNames.get(sample.orgId()) + " · 命中方案 " + hit.getName() + " · " + chosen.code() + " · 优先级 " + hit.getPriority();
            if (chosen.previous() == null && graphs.containsKey(chosen.code())) {
                try {
                    var graph = graphs.get(chosen.code());
                    var visited = graph.simulate(examples).getNodeIds();
                    notes.add("路线推演（不执行服务）" + visited.stream().map(id -> graph.node(id).path("name").asText()).collect(Collectors.joining(" → ")));
                    seats.selfReview(chosen.code(), sample, visited, notes);
                } catch (BizException failure) {
                    notes.add("路线推演未完成，" + failure.getMsg());
                }
            }
            return new Trial(index, match, notes);
        } catch (BizException failure) {
            String reason = label + " · " + failure.getMsg();
            issues.add(reason);
            return new Trial(index, reason, notes);
        }
    }

    List<Previous> previous(String flow) {
        var result = new ArrayList<Previous>();
        previousBindings.getOrDefault(flow, Map.of()).forEach((id, names) -> {
            var release = releases.get(id);
            result.add(new Previous(release.getCode(), release.getPublishedVersion(), List.copyOf(names), FlowGraph.withoutScriptSource(release.getModel())));
        });
        return result;
    }

    List<LocalRoute> bindings() {
        return bindings;
    }

    Map<Long, String> orgNames() {
        return orgNames;
    }

    Map<String, Set<Long>> scopes() {
        return scopes;
    }
}
