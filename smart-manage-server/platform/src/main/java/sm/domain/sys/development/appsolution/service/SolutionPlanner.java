package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Installed;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Member;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.BILL;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.RULE;

/** 只读计划和安装事务内的复算使用同一对象视图。包内引用和规则均按本地将要发布的版本解释。 */
@Component
@RequiredArgsConstructor
class SolutionPlanner {
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final SolutionLedger ledger;
    private final JsonMapper json;
    private final CurrentUserContext user;

    record RuleChange(ConversionDelivery.Resource source, ConversionDelivery.Plan plan) {
    }

    record Plan(SolutionPlanVO view, Installed previous, List<BillDelivery.Plan> bills, List<RuleChange> rules, List<Baseline> baseline) {
    }

    private record Confirmation(String digest, Long actor, Installed previous, List<Baseline> baseline, List<SolutionStepVO> changes) {
    }

    void lock(SolutionPackage bundle) {
        var selection = bundle.manifest().selection();
        // 普通下推先锁规则再锁单据。同类资源统一排序，与单笔发布使用相同的锁。
        rules.lock(Set.copyOf(selection.rules()));
        var keys = new TreeSet<>(selection.bills());
        for (var member : bundle.manifest().ofKind(BILL)) {
            keys.addAll(bills.references(bundle.definition(member).toString()));
        }
        bills.lock(keys);
    }

    Plan plan(SolutionPackage bundle) {
        var manifest = bundle.manifest();
        Installed previous = ledger.installed(manifest.number());
        var steps = new ArrayList<SolutionStepVO>();
        var issues = new ArrayList<String>();
        var designs = new ArrayList<BillDelivery.Plan>();
        var conversions = new ArrayList<RuleChange>();
        var baseline = new ArrayList<Baseline>();
        var definitions = new ArrayList<JsonNode>();
        try {
            ledger.verifyOrigin(manifest);
            boolean same = sameRelease(bundle, previous);
            var managed = ledger.verifyOwnership(manifest.lineage(), manifest.selection());
            Map<String, BillDescriptor> candidates = new HashMap<>();
            var names = new HashSet<String>();
            var changed = new TreeSet<String>();
            for (Member member : ordered(bundle)) {
                String key = member.key();
                try {
                    var plan = bills.plan(key, bundle.definition(member).toString(), candidates);
                    // 对象键和字段即使相同，也不能把代码对象替换成目标环境的同名单据，反之亦然。
                    check(member.referenceSources().equals(plan.referenceSources()), "引用对象的定义来源与方案不符，请核对代码提供方和设计单据");
                    check(!plan.descriptor().operations().contains(BillDescriptor.Operation.WORKFLOW), "审批单据需配套流程审核，本期不支持直接交付");
                    verify(managed, member, plan.previousVersion(), plan.previous());
                    for (String name : plan.tables()) {
                        check(names.add(name), "方案内多张单据占用同一数据库名称 " + name);
                    }
                    int next = plan.descriptor().version();
                    if (next != plan.previousVersion()) {
                        changed.add(key);
                    }
                    if (plan.previous() != null && json.readTree(plan.previous()).path("workflowEnabled").asBoolean(false)) {
                        check(next == plan.previousVersion(), "已启用审批的单据不能单独换版");
                    }
                    candidates.put(key, plan.descriptor());
                    designs.add(plan);
                    baseline.add(base(member, next, plan.definition()));
                    definitions.add(json.readTree(plan.definition()));
                    var details = new ArrayList<>(plan.changes());
                    details.addAll(plan.dependencies());
                    steps.add(step(member, plan.previousVersion(), next, details));
                } catch (BizException exception) {
                    issues.add(key + " · " + exception.getMsg());
                }
            }
            for (var member : manifest.ofKind(RULE)) {
                try {
                    var source = bundle.rule(member);
                    var plan = rules.plan(source, candidates);
                    verify(managed, member, plan.previousVersion(), plan.previous());
                    conversions.add(new RuleChange(source, plan));
                    baseline.add(base(member, plan.version(), plan.definition()));
                    steps.add(step(member, plan.previousVersion(), plan.version(), plan.dependencies()));
                } catch (BizException exception) {
                    issues.add(member.key() + " · " + exception.getMsg());
                }
            }
            rules.checkDependencies(changed, Set.copyOf(manifest.selection().rules()));
            check(!same || steps.stream().allMatch(item -> "KEEP".equals(item.action())), "已安装版本的依赖或目标定义有变化，须重新发布方案");
        } catch (BizException exception) {
            issues.add(exception.getMsg());
        }
        String token = issues.isEmpty() ? SolutionArchive.hash(json.writeValueAsBytes(new Confirmation(bundle.digest(), user.getUserId(), previous, baseline, steps))) : "";
        var view = new SolutionPlanVO(manifest.number(), manifest.name(), manifest.lineage(), manifest.description(), manifest.application(), manifest.release(), bundle.digest(), token,
                previous == null ? null : previous.release(), steps, issues, definitions);
        return new Plan(view, previous, designs, conversions, baseline);
    }

    private static boolean sameRelease(SolutionPackage bundle, Installed previous) {
        if (previous == null) {
            return false;
        }
        var manifest = bundle.manifest();
        check(previous.lineage().equals(manifest.lineage()) && previous.application().equals(manifest.application()), "同编码方案的来源身份或归属不一致");
        int order = SolutionChecks.compare(manifest.release(), previous.release());
        check(order >= 0, "已安装更高版本，不能直接降级");
        check(order != 0 || bundle.digest().equals(previous.digest()), "同一版本号的方案内容不同");
        return order == 0;
    }

    // 成员从未纳管时，目标必须为空。受管后同时核对发布版本与实际落地定义，防止覆盖现场修改。
    private static void verify(Map<String, Baseline> managed, Member item, int previous, String definition) {
        var expected = managed.get(item.kind() + "/" + item.key());
        if (expected == null) {
            check(previous == 0, "已有同编码资源，不允许自动接管");
        } else {
            check(previous > 0 && definition != null && expected.equals(base(item, previous, definition)), "本地发布版本或定义偏离上次安装基线");
        }
    }

    private static Baseline base(Member member, int version, String definition) {
        return new Baseline(member.kind(), member.key(), version, SolutionArchive.hash(definition));
    }

    private static SolutionStepVO step(Member member, int previous, int version, List<String> details) {
        String action = previous == 0 ? "CREATE" : previous == version ? "KEEP" : "UPDATE";
        return new SolutionStepVO(member.kind(), member.key(), member.name(), action, member.version(), previous, version, details);
    }

    List<Member> ordered(SolutionPackage bundle) {
        var pending = new LinkedHashMap<Member, Set<String>>();
        for (var member : bundle.manifest().ofKind(BILL)) {
            pending.put(member, bills.references(bundle.definition(member).toString()));
        }
        var keys = new HashSet<>(bundle.manifest().selection().bills());
        List<Member> order = new ArrayList<>();
        while (!pending.isEmpty()) {
            var ready = pending.entrySet().stream().filter(item -> item.getValue().stream().noneMatch(keys::contains)).map(Map.Entry::getKey).toList();
            check(!ready.isEmpty(), "存在无法按顺序发布的循环引用，请检查 " + String.join("、", keys));
            for (var member : ready) {
                keys.remove(member.key());
                pending.remove(member);
                order.add(member);
            }
        }
        return order;
    }
}
