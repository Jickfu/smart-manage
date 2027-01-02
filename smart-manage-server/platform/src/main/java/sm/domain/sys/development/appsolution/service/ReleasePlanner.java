package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Step;
import sm.domain.sys.development.appsolution.service.SolutionPlanner.RuleChange;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.workflow.WorkflowDelivery;
import sm.system.workflow.WorkflowDevelopment;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 本地候选定义仅在计划中可见。按目标键解析依赖，普通运行目录不读取候选。 */
@Component
@RequiredArgsConstructor
class ReleasePlanner {
    private final ReleaseCatalog catalog;
    private final DirectoryCatalog directories;
    private final SolutionLedger ownership;
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final ReportDelivery reports;
    private final SolutionPlanner solutions;
    private final SolutionWorkflows workflows;
    private final ObjectProvider<WorkflowDevelopment> development;
    private final PublicationImpact impact;
    private final JsonMapper json;
    private final ReleaseGroups groups;
    private final sm.domain.sys.development.billprint.contract.PrintDelivery prints;

    record Batch(ReleaseSelection selection, DirectoryCatalog.Target target, SolutionDirectory directory,
            Map<String, BillDelivery.Plan> objects, List<RuleChange> conversions, List<ReportDelivery.Plan<ReportDefinition>> pages,
            List<sm.domain.sys.development.billprint.contract.PrintDelivery.Plan> templates, ReportDelivery.Plan<HomeLayout> home, List<WorkflowDevelopment.Plan> flows, ReleaseGroups.Snapshot grouping, List<Step> steps, List<String> issues, String evidence) {
    }

    Batch prepare(ApplicationReleaseVO view) {
        ReleaseAccess.authorize(view);
        var source = catalog.load(view.application(), view.mode());
        var selection = ReleaseSelection.of(view, source);
        var copy = selection.copying();
        var target = directories.target(view.target(), false);
        check(copy == (target.appId() == null), "复制目标已存在或协同发布应用不存在");
        var directory = copy ? selection.directory(directories) : null;
        if (copy) {
            directories.groupPermissions(directory, null);
        }
        var steps = new ArrayList<Step>();
        var baseline = verifyMembers(selection, steps);
        var approvals = workflows.candidateDirectory();
        var objects = prepareObjects(selection, approvals, steps);
        var conversions = prepareConversions(selection, objects.descriptors(), approvals, steps);
        var errors = new ArrayList<String>();
        objects.plans().forEach((key, plan) -> plan.publicationIssues().forEach(issue -> errors.add(key + " · " + issue)));
        if (!copy) {
            var changedRules = new TreeSet<String>();
            conversions.stream().map(RuleChange::plan).filter(ConversionDelivery.Plan::changed).forEach(plan -> changedRules.add(plan.number()));
            errors.addAll(impact.issues(objects.changed(), selection.keys(Kind.RULE), selection.keys(Kind.REPORT), changedRules));
        }
        var pagePlans = prepareReports(selection, objects.descriptors(), steps);
        solutions.checkMeasurements(conversions, pagePlans, errors);
        if (!copy) {
            var printSources = new TreeSet<>(objects.changed());
            pagePlans.stream().filter(item -> item.previousVersion() > 0 && item.version() != item.previousVersion()).forEach(item -> printSources.add(item.definition().reportKey()));
            solutions.checkPrintSources(printSources, selection.keys(Kind.PRINT), errors);
        }
        var templates = new ArrayList<sm.domain.sys.development.billprint.contract.PrintDelivery.Plan>();
        for (var item : selection.items(Kind.PRINT)) {
            var dependency = selection.resource(item).dependencies().getFirst().split(":", 2);
            var key = selection.mapping(Kind.valueOf(dependency[0])).get(dependency[1]);
            check(key != null, "请同时选择打印来源：" + dependency[1]);
            var bill = objects.descriptors().get(key);
            Integer version = pagePlans.stream().filter(page -> page.definition().reportKey().equals(key)).map(ReportDelivery.Plan::version).findFirst().orElse(null);
            var template = copy
                    ? prints.plan(prints.findPublished(item.key(), false).definition().bind(item.targetKey(), key, 1), bill, version)
                    : prints.planDraft(item.key(), bill, version);
            check(!copy || template.previousVersion() == 0, "目标模板已存在：" + item.targetKey());
            templates.add(template);
            steps.add(new Step(Kind.PRINT, item.targetKey(), template.definition().name(), template.previousVersion(), template.version(), List.of("打印来源 " + key + " V" + template.definition().sourceVersion())));
        }
        var home = prepareHome(selection, pagePlans, steps, errors);
        var flows = errors.isEmpty() ? prepareFlows(selection, approvals, steps) : List.<WorkflowDevelopment.Plan>of();
        var designs = objects.plans();
        if (!errors.isEmpty()) {
            return new Batch(selection, target, directory, designs, conversions, pagePlans, templates, home, flows, null, List.copyOf(steps), List.copyOf(errors), null);
        }
        var grouping = copy ? groups.snapshot(view.application(), source.app().appId()) : null;
        // 执行前对照整批版本、目录和已编译的结果。选择以外的单据编辑不应使本计划失效。
        var evidence = new ArrayList<Object>();
        evidence.addAll(List.of(source.app(), target, new TreeMap<>(source.menus()), baseline, steps, flows, conversions, pagePlans, templates));
        designs.values().forEach(plan -> {
            evidence.add(plan.definition());
            evidence.add(new TreeMap<>(plan.referenceSources()));
        });
        if (grouping != null) {
            evidence.add(grouping);
        }
        if (home != null) {
            evidence.add(home);
        }
        return new Batch(selection, target, directory, designs, conversions, pagePlans, templates, home, flows, grouping, List.copyOf(steps), List.of(), SolutionArchive.hash(json.writeValueAsBytes(evidence)));
    }

    private Map<String, ReleaseCatalog.Entry> verifyMembers(ReleaseSelection selection, List<Step> steps) {
        var view = selection.view();
        var source = selection.source();
        var baseline = new TreeMap<String, ReleaseCatalog.Entry>();
        ownership.requireLocalPublications(view.items().stream().filter(item -> !item.shared())
                .map(item -> new SolutionLedger.ResourceKey(item.kind().name(), item.targetKey())).toList());
        for (var item : view.items()) {
            var entry = source.entries().get(item.identity());
            baseline.put(item.identity(), entry);
            if (item.shared()) {
                var original = bills.export(item.key());
                var mapped = item.key().equals(item.targetKey()) ? original : bills.export(item.targetKey());
                check(json.readTree(original.definition()).path("masterData").equals(json.readTree(mapped.definition()).path("masterData")),
                        "替换资料的结构、组织范围或公开属性不同：" + item.key());
                steps.add(new Step(Kind.BILL, item.targetKey(), mapped.name(), mapped.version(), mapped.version(),
                        List.of("保留外部依赖 " + item.key() + " → " + item.targetKey())));
            }
        }
        return baseline;
    }

    private record ObjectsPlan(Map<String, BillDelivery.Plan> plans, Map<String, BillDescriptor> descriptors, java.util.Set<String> changed) {
    }

    private ObjectsPlan prepareObjects(ReleaseSelection selection, SolutionWorkflows.Directory approvals, List<Step> steps) {
        var view = selection.view();
        var copy = selection.copying();
        var references = selection.mapping(Kind.BILL);
        var candidates = new LinkedHashMap<String, BillDescriptor>();
        var designs = new LinkedHashMap<String, BillDelivery.Plan>();
        var names = new HashSet<String>();
        var changed = new TreeSet<String>();
        for (var item : selection.ordered()) {
            String key = item.targetKey();
            var resource = selection.resource(item);
            BillDelivery.Plan plan;
            if (copy) {
                var original = bills.export(item.key());
                String definition = bills.remap(original.definition(), key, original.name(), item.tables(), references);
                plan = bills.plan(key, definition, candidates, view.target());
                check(plan.previousVersion() == 0, "目标单据已存在：" + key);
            } else {
                plan = bills.planDraft(key, candidates);
            }
            for (var name : plan.tables()) {
                check(names.add(name), "成员间物理名称冲突：" + name);
            }
            var descriptor = plan.descriptor();
            if (plan.previousVersion() != descriptor.version()) {
                changed.add(key);
            }
            candidates.put(key, descriptor);
            designs.put(key, plan);
            approvals.add(key, descriptor.name(), descriptor.operations().contains(BillDescriptor.Operation.WORKFLOW), plan.definition(), resource.version(), descriptor.version());
            var details = new ArrayList<>(plan.changes());
            details.addAll(plan.dependencies());
            details.addAll(resource.details());
            steps.add(new Step(Kind.BILL, key, descriptor.name(), plan.previousVersion(), descriptor.version(), details,
                    plan.evolution() == null ? null : plan.evolution().redacted()));
        }
        return new ObjectsPlan(designs, candidates, changed);
    }

    private List<RuleChange> prepareConversions(ReleaseSelection selection, Map<String, BillDescriptor> candidates,
            SolutionWorkflows.Directory approvals, List<Step> steps) {
        var copy = selection.copying();
        var references = selection.mapping(Kind.BILL);
        var conversions = new ArrayList<RuleChange>();
        for (var item : selection.items(Kind.RULE)) {
            ConversionDelivery.Resource rule;
            if (copy) {
                var original = rules.find(item.key());
                check(original != null && original.definition() != null && rules.find(item.targetKey()) == null, "来源规则缺失或目标编码已占用：" + item.targetKey());
                rule = rules.remap(original, item.targetKey(), references);
            } else {
                rule = rules.draft(item.key());
            }
            var plan = copy ? rules.plan(rule, candidates) : rules.planDraft(rule, candidates);
            approvals.add(rule.item(), plan.version());
            conversions.add(new RuleChange(rule, plan));
            steps.add(new Step(Kind.RULE, plan.number(), rule.item().name(), plan.previousVersion(), plan.version(), plan.dependencies()));
        }
        return conversions;
    }

    private List<ReportDelivery.Plan<ReportDefinition>> prepareReports(ReleaseSelection selection, Map<String, BillDescriptor> candidates, List<Step> steps) {
        var view = selection.view();
        var copy = selection.copying();
        var references = selection.mapping(Kind.BILL);
        var pagePlans = new ArrayList<ReportDelivery.Plan<ReportDefinition>>();
        for (var item : selection.items(Kind.REPORT)) {
            String key = item.targetKey();
            String sourceKey = selection.resource(item).dependencies().getFirst().substring("BILL:".length());
            var bill = candidates.get(references.get(sourceKey));
            check(bill != null || !copy, "复制应用时须为报表提供目标应用内的已发布来源：" + sourceKey);
            ReportDelivery.Plan<ReportDefinition> plan;
            if (copy) {
                var original = reports.find(item.key()).definition();
                var report = new ReportDefinition(key, original.name(), bill.objectKey(), bill.version(), original.fieldId(), original.fieldType(),
                        original.scale(), original.unit(), original.grouping(), original.statuses(), original.period(),
                        original.lines() == null || !original.lines().chain() ? original.lines() : original.lines().copyWithRule(selection.mapping(Kind.RULE).get(original.lines().ruleNumber())));
                plan = reports.plan(report, bill, view.target());
                check(plan.previousVersion() == 0, "报表目标已存在：" + key);
            } else {
                plan = reports.planDraft(key, bill);
            }
            pagePlans.add(plan);
            var details = new ArrayList<>(selection.resource(item).details());
            details.add("绑定 " + plan.definition().objectKey() + " V" + plan.definition().sourceVersion());
            steps.add(new Step(Kind.REPORT, key, plan.definition().name(), plan.previousVersion(), plan.version(), details));
        }
        return pagePlans;
    }

    private ReportDelivery.Plan<HomeLayout> prepareHome(ReleaseSelection selection, List<ReportDelivery.Plan<ReportDefinition>> pagePlans, List<Step> steps, List<String> errors) {
        var view = selection.view();
        var copy = selection.copying();
        var pages = new LinkedHashMap<String, ReportDefinition>();
        pagePlans.forEach(plan -> pages.put(plan.definition().reportKey(), plan.definition()));
        ReportDelivery.Plan<HomeLayout> home = null;
        if (!selection.items(Kind.HOME).isEmpty()) {
            if (copy) {
                var layout = reports.home(view.application()).definition();
                var keys = selection.mapping(Kind.REPORT);
                var copied = new HomeLayout(layout.cards().stream().map(card -> new HomeLayout.Card(keys.get(card.reportKey()), card.title(), card.kind(), card.span())).toList());
                home = reports.planHome(view.target(), copied, pages);
                check(home.previousVersion() == 0, "目标首页已存在");
            } else {
                home = reports.planHomeDraft(view.application(), pages);
            }
            steps.add(new Step(Kind.HOME, view.target(), "应用首页", home.previousVersion(), home.version(),
                    home.definition().cards().stream().map(card -> card.title() + " → " + card.reportKey()).toList()));
        } else if (!copy) {
            solutions.verifyLocalHome(view.application(), pages, errors);
        }
        return home;
    }

    private List<WorkflowDevelopment.Plan> prepareFlows(ReleaseSelection selection, SolutionWorkflows.Directory approvals, List<Step> steps) {
        var references = selection.mapping(Kind.BILL);
        var flows = new ArrayList<WorkflowDevelopment.Plan>();
        if (!selection.items(Kind.FLOW).isEmpty()) {
            var provider = development.getIfAvailable();
            check(provider != null, "未装配工作流，不能发布审批流程");
            var businesses = approvals.candidates();
            for (var item : selection.items(Kind.FLOW)) {
                var info = selection.resource(item);
                var original = info.dependencies().getFirst().substring("BILL:".length());
                var candidate = businesses.get(references.get(original));
                check(candidate != null, "请纳入启用审批的来源单据：" + original);
                var option = new WorkflowDelivery.Option(item.key(), info.name(), info.version(), original, info.dependencies().stream().skip(1).map(key -> key.substring(5)).toList());
                var flow = provider.prepare(option, item.targetKey(), candidate, selection.mapping(Kind.RULE));
                flows.add(flow);
                steps.add(new Step(Kind.FLOW, flow.code(), flow.name(), flow.previousVersion(), flow.version(), flow.details()));
            }
        }
        return flows;
    }
}
