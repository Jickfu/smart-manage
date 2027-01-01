package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appsolution.model.form.SolutionFlowForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionFlowVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionMemberVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowDelivery;
import sm.system.workflow.WorkflowDelivery.Candidate;
import sm.system.workflow.WorkflowDelivery.Option;
import sm.system.workflow.WorkflowInstallation;
import sm.system.workflow.WorkflowReview;
import sm.system.workflow.WorkflowReview.Assessment;
import sm.system.workflow.WorkflowReview.Settings;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.BILL;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.FLOW;

/** 仅组装本次交付的单据、规则和发布版。流程领域负责解释节点、参与人和环境依赖。 */
@Component
@RequiredArgsConstructor
class SolutionWorkflows {
    private final ObjectProvider<WorkflowDelivery> delivery;
    private final ObjectProvider<WorkflowReview> reviews;
    private final BillDelivery bills;
    private final ConversionDelivery rules;

    List<SolutionFlowVO> options(List<SolutionMemberVO> objects) {
        var provider = delivery.getIfAvailable();
        if (provider == null || objects.isEmpty()) {
            return List.of();
        }
        var keys = objects.stream().filter(item -> BILL.equals(item.objectKind())).map(SolutionMemberVO::key).collect(Collectors.toSet());
        if (keys.isEmpty()) {
            return List.of();
        }
        return provider.catalog(keys).stream().map(item -> new SolutionFlowVO(item.code(), item.name(), item.version(), item.business(), item.rules())).toList();
    }

    List<Option> selected(Selection selection) {
        if (selection.flows().isEmpty()) {
            return List.of();
        }
        var options = required().catalog(Set.copyOf(selection.bills())).stream()
                .collect(Collectors.toMap(item -> new SolutionFlowForm(item.code(), item.version()), item -> item));
        var selected = new ArrayList<Option>();
        for (var flow : selection.flows()) {
            var option = options.get(flow);
            check(option != null, "请核对流程发布版本及所属单据：" + flow.key() + " V" + flow.version());
            check(selection.rules().containsAll(option.rules()), "请同时选入流程 " + flow.key() + " 使用的转换规则：" + String.join("、", option.rules()));
            selected.add(option);
        }
        return selected;
    }

    private WorkflowDelivery required() {
        var provider = delivery.getIfAvailable();
        check(provider != null, "未安装工作流领域，无法处理包含流程的应用方案");
        return provider;
    }

    List<SolutionArchive.Flow> export(Selection selection, List<BillDelivery.Snapshot> objects, List<ConversionDelivery.Resource> conversions) {
        var selected = selected(selection);
        var included = selected.stream().map(Option::business).collect(Collectors.toSet());
        var directory = new Directory();
        for (var bill : objects) {
            check(!bill.workflowEnabled() || included.contains(bill.objectKey()), "请为审批单据选入已发布流程：" + bill.objectKey());
            directory.add(bill.objectKey(), bill.name(), bill.workflowEnabled(), bill.definition(), bill.version(), bill.version());
        }
        if (selected.isEmpty()) {
            return List.of();
        }
        conversions.forEach(rule -> directory.add(rule.item(), rule.item().version()));
        var candidates = directory.candidates();
        var provider = required();
        var snapshots = new ArrayList<SolutionArchive.Flow>();
        for (var flow : selected) {
            var business = candidates.get(flow.business());
            check(business != null, "流程所属单据未启用审批：" + flow.business());
            String definition = provider.export(flow.code(), flow.version(), business);
            snapshots.add(new SolutionArchive.Flow(flow.code(), flow.name(), flow.version(), definition));
        }
        return snapshots;
    }

    /** 预检与审核共享同一份目标业务目录及上次实际安装的流程身份。 */
    record Target(SolutionPackage bundle, Map<String, Candidate> candidates, Map<String, Baseline> managed) {
        WorkflowReview.Source source(SolutionPackage.Member member) {
            return new WorkflowReview.Source(member.key(), member.name(), member.version(), bundle.definition(member).toString(), baseline(member.key()));
        }

        WorkflowInstallation.Baseline baseline(String code) {
            var previous = managed.get(FLOW + "/" + code);
            return previous == null ? null : new WorkflowInstallation.Baseline(previous.version(), previous.digest());
        }
    }

    Target target(SolutionPackage bundle, List<BillDelivery.Plan> designs, List<SolutionPlanner.RuleChange> conversions, Map<String, Baseline> managed) {
        var directory = new Directory();
        var sources = bundle.manifest().ofKind(BILL).stream().collect(Collectors.toMap(SolutionPackage.Member::key, SolutionPackage.Member::version));
        for (var plan : designs) {
            var descriptor = plan.descriptor();
            directory.add(descriptor.objectKey(), descriptor.name(), descriptor.operations().contains(BillDescriptor.Operation.WORKFLOW),
                    plan.definition(), sources.get(descriptor.objectKey()), descriptor.version());
        }
        conversions.forEach(rule -> directory.add(rule.source().item(), rule.plan().version()));
        return new Target(bundle, directory.candidates(), managed);
    }

    void preview(Target target, boolean sameRelease, List<SolutionStepVO> steps, List<String> issues) {
        var provider = required();
        var bundle = target.bundle();
        var candidates = target.candidates();
        var uncovered = new HashSet<>(candidates.keySet());
        for (var member : bundle.manifest().ofKind(FLOW)) {
            try {
                var source = target.source(member);
                check(!sameRelease || source.baseline() != null, "已安装流程缺少纳管基线，请核对安装记录");
                var result = provider.preview(source, candidates, sameRelease);
                check(candidates.containsKey(result.business()), "未选择对应的审批单据");
                uncovered.remove(result.business());
                if (sameRelease && result.issues().isEmpty()) {
                    steps.add(SolutionPlanner.step(member, result.previousVersion(), result.previousVersion(), result.details()));
                } else {
                    steps.add(new SolutionStepVO(FLOW, member.key(), member.name(), "REVIEW", member.version(), result.previousVersion(), 0, result.details(), null));
                }
                result.issues().forEach(issue -> issues.add("流程 " + member.key() + " · " + issue));
            } catch (BizException failure) {
                issues.add("流程 " + member.key() + " · " + failure.getMsg());
            }
        }
        uncovered.stream().sorted().forEach(key -> issues.add(key + " · 必审单据缺少可用的流程发布版"));
    }

    Assessment review(Target target, Settings settings, Set<String> changed, Set<String> affected, List<SolutionStepVO> steps, List<String> issues) {
        var provider = reviews.getIfAvailable();
        check(provider != null, "未安装工作流领域，无法审核流程候选");
        var bundle = target.bundle();
        var candidates = target.candidates();
        var members = bundle.manifest().ofKind(FLOW);
        var sources = members.stream().map(target::source).toList();
        // 配置了映射时按目标选择重新解释引用，不能继续把来源同码匹配的缺项当作阻断。
        var result = provider.assess(sources, candidates, settings, changed, affected);
        var flows = result.flows().stream().collect(Collectors.toMap(WorkflowReview.Flow::code, flow -> flow));
        var uncovered = new TreeSet<>(candidates.keySet());
        var plans = result.plans().stream().collect(Collectors.toMap(WorkflowInstallation.Plan::code, plan -> plan));
        for (var member : members) {
            var flow = flows.get(member.key());
            if (flow == null || !candidates.containsKey(flow.business())) {
                issues.add("流程 " + member.key() + " · 流程定义或所属审批单据不可用");
                continue;
            }
            uncovered.remove(flow.business());
            var planned = plans.get(member.key());
            var previous = target.baseline(member.key());
            int version = previous == null ? 0 : previous.version();
            if (planned == null) {
                steps.add(new SolutionStepVO(FLOW, member.key(), member.name(), "REVIEW", member.version(), version, 0, flow.details(), null));
            } else {
                check(flow.business().equals(planned.business()) && version == planned.previousVersion() && planned.version() > 0
                        && (planned.version() == version || planned.version() == version + 1), "流程 " + member.key() + " 的目标发布版本或所属单据不符");
                steps.add(SolutionPlanner.step(member, version, planned.version(), flow.details()));
            }
        }
        uncovered.forEach(key -> issues.add(key + " · 必审单据缺少可用的流程发布版"));
        issues.addAll(result.issues());
        check(!issues.isEmpty() || plans.size() == members.size() && members.stream().allMatch(member -> plans.containsKey(member.key())), "流程落地计划不完整，请重新核对");
        return result;
    }

    List<String> impacts(Set<String> changed, List<String> affected) {
        var provider = delivery.getIfAvailable();
        return provider == null || changed.isEmpty() ? List.of() : provider.impacts(Set.copyOf(changed), Set.copyOf(affected));
    }

    /** 来源快照与目标预检共用构造过程。业务服务签名按本地候选版生成，来源绑定证据独立保留。 */
    Directory candidateDirectory() {
        return new Directory();
    }

    final class Directory {
        private final Map<String, String> names = new HashMap<>();
        private final Map<String, Approval> approvals = new LinkedHashMap<>();

        void add(String key, String name, boolean enabled, String definition, int sourceVersion, int localVersion) {
            names.put(key, name);
            if (enabled) {
                approvals.put(key, new Approval(definition, sourceVersion, localVersion, new ArrayList<>(), new HashMap<>()));
            }
        }

        void add(ConversionDelivery.Item item, int version) {
            var source = approvals.get(item.sourceKey());
            // 交互式转换不代表提供方支持后台代理，流程仅可绑定设计单据之间的规则。
            if (source != null && item.codeKey() == null) {
                source.services().add(rules.workflowService(item, version, names.get(item.sourceKey()), names.get(item.targetKey())));
                source.ruleVersions().put(item.number(), item.version());
            }
        }

        Map<String, Candidate> candidates() {
            var result = new LinkedHashMap<String, Candidate>();
            approvals.forEach((key, source) -> {
                var approval = bills.approval(source.definition(), source.localVersion(), source.services());
                result.put(key, new Candidate(approval.business(), source.sourceVersion(), Map.copyOf(source.ruleVersions()), approval.referenceFields()));
            });
            return Map.copyOf(result);
        }
    }

    private record Approval(String definition, int sourceVersion, int localVersion, List<BusinessService> services, Map<String, Integer> ruleVersions) {
    }
}
