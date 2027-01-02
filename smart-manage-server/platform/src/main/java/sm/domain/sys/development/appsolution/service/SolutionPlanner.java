package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Installed;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Member;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowReview.Assessment;
import sm.system.workflow.WorkflowReview.Settings;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.BILL;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.HOME;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.REPORT;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.RULE;

/** 只读计划和安装事务内的复算使用同一对象视图。包内引用和规则均按本地将要发布的版本解释。 */
@Component
@RequiredArgsConstructor
class SolutionPlanner {
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final SolutionLedger ledger;
    private final SolutionWorkflows workflows;
    private final JsonMapper json;
    private final CurrentUserContext user;
    private final DirectoryInstallation directories;
    private final ReportDelivery reports;
    private final PrintDelivery prints;

    record RuleChange(ConversionDelivery.Resource source, ConversionDelivery.Plan plan) {
    }

    record Plan(SolutionPlanVO view, Installed previous, List<BillDelivery.Plan> bills, List<RuleChange> rules, List<Baseline> baseline, DirectoryInstallation.Plan directory,
            List<ReportDelivery.Plan<ReportDefinition>> reports, ReportDelivery.Plan<HomeLayout> home, List<PrintDelivery.Plan> prints) {
    }

    private record Confirmation(String digest, Long actor, Installed previous, List<Baseline> baseline, List<SolutionStepVO> changes,
            @JsonInclude(JsonInclude.Include.NON_NULL) SolutionDirectoryPlanVO directory) {
    }

    void lock(SolutionPackage bundle) {
        var selection = bundle.manifest().selection();
        // 普通下推先锁规则再锁单据。同类资源统一排序，与单笔发布使用相同的锁。
        rules.lock(Set.copyOf(selection.rules()));
        var directory = bundle.manifest().directory();
        // 目录已经核对全部包内页面的默认入口，还可能包含指向包外报表的别名。两者都需锁定发布身份。
        var reportKeys = directory == null ? Set.copyOf(selection.reports()) : directory.reportKeys();
        reports.lock(reportKeys, directory == null && reportKeys.isEmpty() ? null : bundle.manifest().application());
        var keys = new TreeSet<>(selection.bills());
        for (var member : bundle.manifest().ofKind(BILL)) {
            keys.addAll(bills.references(bundle.definition(member).toString()));
        }
        if (directory != null) {
            // 包外入口同样依赖已发布目标，随其他依赖一起按对象键排序并锁定。
            directory.menus().stream().filter(menu -> !menu.group() && !menu.report()).map(SolutionDirectory.Menu::objectKey).forEach(keys::add);
        }
        bills.lock(keys);
        // 与单据独立发布一致，先保留对象键，最后取得应用和菜单锁。
        directories.lock(bundle.manifest());
    }

    Plan plan(SolutionPackage bundle) {
        return prepare(bundle, null).plan();
    }

    record Review(Plan plan, Assessment assessment) {
    }

    Review review(SolutionPackage bundle, Settings settings) {
        check(bundle.manifest().hasFlows() && settings != null, "请选择流程包并填写审核设置");
        return prepare(bundle, settings);
    }

    private Review prepare(SolutionPackage bundle, Settings settings) {
        // 普通包与流程候选预检可能读取存量聚合，等待业务记录锁也必须有界。
        ledger.limitLockWait();
        Assessment assessment = null;
        DirectoryInstallation.Plan directory = null;
        var manifest = bundle.manifest();
        Installed previous = null;
        var steps = new ArrayList<SolutionStepVO>();
        var diagnostics = new SolutionDiagnostics();
        var issues = diagnostics.issues;
        var impacts = new ArrayList<String>();
        var designs = new ArrayList<BillDelivery.Plan>();
        var conversions = new ArrayList<RuleChange>();
        var statistics = new ArrayList<ReportDelivery.Plan<ReportDefinition>>();
        var templates = new ArrayList<PrintDelivery.Plan>();
        ReportDelivery.Plan<HomeLayout> home = null;
        var baseline = new ArrayList<Baseline>();
        var definitions = new ArrayList<JsonNode>();
        try {
            previous = ledger.installed(manifest.number());
            ledger.verifyOrigin(manifest);
            boolean same = sameRelease(bundle, previous);
            directory = directories.plan(manifest, same, issues);
            boolean creating = directory != null && directory.view().create();
            // 同一应用可安装多个方案。首次安装某个方案时，目标应用也可能已经上线。
            // 无目录包的目标已由目录预检确认启用，含流程的包必须在安装事务内完成审批切换。
            boolean requireNumberBinding = directory == null || directory.target().enabled() || manifest.hasFlows();
            var managed = ledger.verifyOwnership(manifest);
            Map<String, BillDescriptor> candidates = new HashMap<>();
            var invalidBills = new HashSet<String>();
            var names = new HashSet<String>();
            var changed = new TreeSet<String>();
            for (Member member : ordered(bundle)) {
                String key = member.key();
                try {
                    String definition = bundle.definition(member).toString();
                    var origin = previous == null ? null : previous.origins().get(key);
                    if (manifest.migrations() != null) {
                        check((origin != null) == managed.containsKey(BILL + "/" + key), "上次安装回执与成员基线不一致，无法确认升级路径");
                    }
                    var fills = SolutionMigrations.pending(manifest, member, origin);
                    var plan = bills.plan(key, definition, candidates, creating ? manifest.application() : null, fills);
                    // 包外同名目标也必须满足来源端的对象种类、资料结构和组织范围。
                    for (var target : plan.referenceSources().entrySet()) {
                        check(target.getValue().equals(member.referenceSources().get(target.getKey())),
                                "引用对象 " + target.getKey() + " 的定义来源与方案不符，请核对对象种类、资料结构和组织范围");
                    }
                    check(member.referenceSources().size() == plan.referenceSources().size(), "方案清单包含正文未使用的引用对象");
                    check(manifest.hasFlows() || !plan.descriptor().operations().contains(BillDescriptor.Operation.WORKFLOW), "审批单据需配套流程审核，不能通过普通方案交付");
                    for (String name : plan.tables()) {
                        check(names.add(name), "方案内多个对象占用同一数据库名称 " + name);
                    }
                    int next = plan.descriptor().version();
                    // 即使本地定义未纳管，也要展示换版可能牵涉的包外流程，不得先行覆盖。
                    if (plan.previousVersion() > 0 && next != plan.previousVersion()) {
                        changed.add(key);
                    }
                    verify(managed, member, plan.previousVersion(), plan.previous(), diagnostics);
                    plan.publicationIssues().forEach(reason -> diagnostics.member(member, "PUBLICATION", plan.previousVersion(), key + " · " + reason));
                    if (!same && requireNumberBinding && plan.pendingNumberBinding()) {
                        diagnostics.member(member, "NUMBERING", plan.previousVersion(), key + " · 本地编号规则尚未绑定，" + (directory == null
                                ? "无目录方案只能安装到已上线应用，请改用随方案编号"
                                : "不能直接上线或切换审批。请改用随方案编号，或先在未上线应用中安装普通包，绑定后再上线"));
                    }
                    if (!manifest.hasFlows() && plan.previous() != null && json.readTree(plan.previous()).path("workflowEnabled").asBoolean(false)) {
                        check(next == plan.previousVersion(), "已启用审批的单据不能单独换版");
                    }
                    candidates.put(key, plan.descriptor());
                    designs.add(plan);
                    baseline.add(base(member, next, plan.definition()));
                    definitions.add(json.readTree(plan.definition()));
                    var details = new ArrayList<>(plan.changes());
                    details.addAll(plan.dependencies());
                    if (manifest.migrations() != null && origin != null && origin.version() < member.version()) {
                        details.add("已核对来源升级路径 V" + origin.version() + " → V" + member.version() + "，回填声明 " + fills.size() + " 项");
                    }
                    steps.add(new SolutionStepVO(member.kind(), key, member.name(), action(plan.previousVersion(), next), member.version(),
                            plan.previousVersion(), next, details, member.objectKind(), manifest.migrations() == null ? null : member.digest(),
                            plan.evolution() == null ? null : plan.evolution().redacted()));
                } catch (BizException exception) {
                    invalidBills.add(key);
                    diagnostics.failure(member, managed.get(BILL + "/" + key), "", exception);
                }
            }
            for (var member : manifest.ofKind(RULE)) {
                try {
                    var source = bundle.rule(member);
                    if (invalidBills.contains(source.item().sourceKey()) || invalidBills.contains(source.item().targetKey())) {
                        continue;
                    }
                    var plan = rules.plan(source, candidates);
                    verify(managed, member, plan.previousVersion(), plan.previous(), diagnostics);
                    conversions.add(new RuleChange(source, plan));
                    baseline.add(base(member, plan.version(), plan.definition()));
                    steps.add(step(member, plan.previousVersion(), plan.version(), plan.dependencies()));
                } catch (BizException exception) {
                    diagnostics.failure(member, managed.get(RULE + "/" + member.key()), "转换规则 ", exception);
                }
            }
            var affected = rules.affected(changed);
            impacts.addAll(workflows.impacts(changed, affected));
            var included = Set.copyOf(manifest.selection().rules());
            var external = affected.stream().filter(number -> !included.contains(number)).toList();
            if (!external.isEmpty()) {
                diagnostics.external(RULE, external, "单据升级会使包外已发布的转换规则失效，请一并处理：" + String.join("、", external));
            }
            if (!changed.isEmpty()) {
                var outside = reports.affected(changed).stream().filter(key -> !bundle.reports().containsKey(key)).toList();
                if (!outside.isEmpty()) {
                    diagnostics.external(REPORT, outside, "单据升级会使包外已发布的报表失效，请一并处理：" + String.join("、", outside));
                }
            }
            var pages = new HashMap<String, ReportDefinition>();
            for (var member : manifest.ofKind(REPORT)) {
                var report = bundle.reports().get(member.key());
                if (invalidBills.contains(report.objectKey())) {
                    continue;
                }
                try {
                    var source = candidates.get(report.objectKey());
                    if (source == null) {
                        source = reports.codeSource(report);
                    }
                    var plan = reports.plan(report, source, creating ? manifest.application() : null);
                    recordPage(managed, member, plan, diagnostics, baseline);
                    statistics.add(plan);
                    pages.put(member.key(), plan.definition());
                    steps.add(step(member, plan.previousVersion(), plan.version(), List.of("来源单据 " + source.objectKey() + " · V" + source.version())));
                } catch (BizException exception) {
                    diagnostics.failure(member, managed.get(REPORT + "/" + member.key()), "报表 ", exception);
                }
            }
            checkMeasurements(conversions, statistics, issues);
            var printSources = new TreeSet<>(changed);
            statistics.stream().filter(item -> item.previousVersion() > 0 && item.version() != item.previousVersion()).forEach(item -> printSources.add(item.definition().reportKey()));
            checkPrintSources(printSources, bundle.prints().keySet(), diagnostics);
            for (var member : manifest.ofKind(SolutionPackage.PRINT)) {
                try {
                    var template = bundle.prints().get(member.key());
                    // 随包来源已有阻断项。不能把尚未生成的候选误报为缺少来源。
                    if (invalidBills.contains(template.sourceKey()) || template.report() && bundle.reports().containsKey(template.sourceKey()) && !pages.containsKey(template.sourceKey())) {
                        continue;
                    }
                    Integer reportVersion = statistics.stream().filter(item -> item.definition().reportKey().equals(template.sourceKey())).map(ReportDelivery.Plan::version).findFirst().orElse(null);
                    var plan = prints.plan(template, candidates.get(template.sourceKey()), reportVersion);
                    verify(managed, member, plan.previousVersion(), plan.previous() == null ? null : json.writeValueAsString(plan.previous()), diagnostics);
                    baseline.add(base(member, plan.version(), json.writeValueAsString(plan.definition())));
                    templates.add(plan);
                    steps.add(step(member, plan.previousVersion(), plan.version(), List.of("打印来源 " + template.sourceKey() + " · V" + plan.definition().sourceVersion())));
                } catch (BizException exception) {
                    diagnostics.failure(member, managed.get(member.kind() + "/" + member.key()), "打印模板 ", exception);
                }
            }
            if (bundle.home() != null && pages.size() == bundle.reports().size()) {
                var member = manifest.ofKind(HOME).getFirst();
                try {
                    home = reports.planHome(manifest.application(), bundle.home(), Map.copyOf(pages));
                    recordPage(managed, member, home, diagnostics, baseline);
                    var dependencies = home.definition().cards().stream().map(card -> "报表 " + card.reportKey()).distinct().toList();
                    steps.add(step(member, home.previousVersion(), home.version(), dependencies));
                } catch (BizException exception) {
                    diagnostics.failure(member, managed.get(member.kind() + "/" + member.key()), "应用首页 ", exception);
                }
            } else if (bundle.home() == null) {
                verifyLocalHome(manifest.application(), pages, issues);
            }
            // 目录构造失败时不能拿残缺的单据或服务去解析流程，否则会把有效的映射、方案和样例误报为失效。
            if (manifest.hasFlows() && invalidBills.isEmpty() && conversions.size() == included.size()) {
                var target = workflows.target(bundle, designs, conversions, managed);
                if (settings == null) {
                    workflows.preview(target, same, steps, issues);
                } else {
                    assessment = workflows.review(target, settings, Set.copyOf(changed), Set.copyOf(affected), steps, issues);
                }
            }
            check(!same || settings == null, "该版本已安装，不能重复安装或切换审批");
            // 同版流程包只允许查看预检结果。流程参与方已经对照本地定义、草稿及发布快照核验过纳管基线。
            check(!same || steps.stream().allMatch(item -> "KEEP".equals(item.action()) || SolutionPackage.FLOW.equals(item.kind())), "已安装版本的依赖或目标定义有变化，须重新发布方案");
        } catch (BizException exception) {
            issues.add(exception.getMsg());
        }
        var directoryView = directory == null ? null : directory.view();
        String token = !manifest.hasFlows() && issues.isEmpty() ? SolutionArchive.hash(json.writeValueAsBytes(new Confirmation(bundle.digest(), user.getUserId(), previous, baseline, steps, directoryView))) : "";
        var view = new SolutionPlanVO(manifest.number(), manifest.name(), manifest.lineage(), manifest.description(), manifest.application(), manifest.release(), bundle.digest(), token,
                previous == null ? null : previous.release(), steps, issues, definitions, manifest.hasFlows(), impacts, directoryView, List.copyOf(diagnostics.conflicts));
        return new Review(new Plan(view, previous, designs, conversions, baseline, directory, statistics, home, templates), assessment);
    }

    /** 计划中的数量绑定尚未落库。对比候选规则与报表，并保护未在本批选择的现行报表。 */
    void checkMeasurements(List<RuleChange> rules, List<ReportDelivery.Plan<ReportDefinition>> pages, List<String> issues) {
        if (rules.isEmpty()) {
            return;
        }
        var selected = new LinkedHashMap<String, ReportDefinition>();
        pages.forEach(page -> selected.put(page.definition().reportKey(), page.definition()));
        var candidates = new HashMap<String, JsonNode>();
        for (var rule : rules) {
            candidates.put(rule.plan().number(), json.readTree(rule.plan().definition()));
        }
        reports.dependingOn(candidates.keySet()).forEach(item -> selected.putIfAbsent(item.reportKey(), item));
        for (var report : selected.values()) {
            var lines = report.lines();
            if (lines == null || !lines.chain()) {
                continue;
            }
            var rule = candidates.get(lines.ruleNumber());
            if (rule != null && !matchesMeasurement(rule, report)) {
                issues.add("报表 " + report.reportKey() + " 与候选规则 " + lines.ruleNumber() + " 的计量字段不匹配，请同步更新");
            }
        }
    }

    static boolean matchesMeasurement(JsonNode rule, ReportDefinition report) {
        var source = rule.path("source");
        return report.objectKey().equals(source.path("objectKey").asString()) && source.path("version").asInt() == report.sourceVersion()
                && rule.path("entries").values().stream().anyMatch(entry -> entry.path("sourceEntryId").asString().equals(report.lines().measuredEntryId())
                        && entry.path("sourceQuantityFieldId").asString().equals(report.lines().measureFieldId()));
    }

    void checkPrintSources(Set<String> changed, java.util.Collection<String> selected, List<String> issues) {
        checkPrintSources(changed, selected, new SolutionDiagnostics(issues));
    }

    private void checkPrintSources(Set<String> changed, java.util.Collection<String> selected, SolutionDiagnostics diagnostics) {
        var missing = prints.affected(changed).stream().filter(key -> !selected.contains(key)).toList();
        if (!missing.isEmpty()) {
            diagnostics.external(SolutionPackage.PRINT, missing, "请一并重绑已启用的打印模板：" + String.join("、", missing));
        }
    }

    private void recordPage(Map<String, Baseline> managed, Member member, ReportDelivery.Plan<?> plan, SolutionDiagnostics diagnostics, List<Baseline> baseline) {
        // 目标报表已重绑到本地单据版本。安装基线必须取实际将发布的正文，不能沿用来源文件摘要。
        String previous = plan.previous() == null ? null : json.writeValueAsString(plan.previous());
        verify(managed, member, plan.previousVersion(), previous, diagnostics);
        baseline.add(base(member, plan.version(), json.writeValueAsString(plan.definition())));
    }

    /** 同包首页按新版布局校验。只交付报表时，仍要保护现场或另一方案已经在用的合计卡片。 */
    void verifyLocalHome(String application, Map<String, ReportDefinition> pages, List<String> issues) {
        if (pages.values().stream().noneMatch(report -> report.fieldId() == null)) {
            return;
        }
        var home = reports.home(application);
        if (home != null) {
            for (var card : home.definition().cards()) {
                var report = pages.get(card.reportKey());
                if ("TOTAL".equals(card.kind()) && report != null && report.fieldId() == null) {
                    issues.add("目标首页卡片「" + card.title() + "」仍使用报表 " + card.reportKey() + " 的合计指标，请先调整首页或随包升级");
                }
            }
        }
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
    private static void verify(Map<String, Baseline> managed, Member item, int previous, String definition, SolutionDiagnostics diagnostics) {
        // 归属问题阻止执行，但不会让已校验的结构从候选目录消失，否则引用方会误报缺少单据。
        var expected = managed.get(item.kind() + "/" + item.key());
        String resource = RULE.equals(item.kind()) ? "转换规则 " + item.key() : item.key();
        if (expected == null) {
            if (previous != 0) {
                diagnostics.member(item, "OWNERSHIP", previous, resource + " · 已有同编码资源，不允许自动接管");
            }
        } else if (previous <= 0 || definition == null || !expected.equals(base(item, previous, definition))) {
            diagnostics.member(item, "BASELINE", previous, resource + " · 本地发布版本或定义偏离上次安装基线（上次落地 V" + expected.version() + "）");
        }
    }

    private static Baseline base(Member member, int version, String definition) {
        return new Baseline(member.kind(), member.key(), version, SolutionArchive.hash(definition));
    }

    private static String action(int previous, int version) {
        return previous == 0 ? "CREATE" : previous == version ? "KEEP" : "UPDATE";
    }

    static SolutionStepVO step(Member member, int previous, int version, List<String> details) {
        return new SolutionStepVO(member.kind(), member.key(), member.name(), action(previous, version), member.version(), previous, version, details, member.objectKind());
    }

    List<Member> ordered(SolutionPackage bundle) {
        var pending = new LinkedHashMap<Member, Set<String>>();
        for (var member : bundle.manifest().ofKind(BILL)) {
            pending.put(member, bills.references(bundle.definition(member).toString()));
        }
        return order(pending, Member::key);
    }

    /** 只排序建表和定义解析所需的正向引用。反向联查与菜单不产生发布顺序。 */
    static <T> List<T> order(Map<T, Set<String>> references, java.util.function.Function<T, String> key) {
        var pending = new LinkedHashMap<>(references);
        var keys = new java.util.TreeSet<String>();
        pending.keySet().forEach(item -> keys.add(key.apply(item)));
        List<T> order = new ArrayList<>();
        while (!pending.isEmpty()) {
            var ready = pending.entrySet().stream().filter(item -> item.getValue().stream().noneMatch(keys::contains)).map(Map.Entry::getKey).toList();
            if (ready.isEmpty()) {
                // 沿剩余正向依赖找出一条真实环路，排除仅依赖环路的其他单据。
                var blocked = new HashMap<String, Set<String>>();
                pending.forEach((member, dependencies) -> blocked.put(key.apply(member), dependencies));
                List<String> chain = new ArrayList<>();
                String current = keys.first();
                while (!chain.contains(current)) {
                    chain.add(current);
                    current = blocked.get(current).stream().filter(keys::contains).sorted().findFirst().orElseThrow();
                }
                var cycle = chain.subList(chain.indexOf(current), chain.size());
                throw new BizException(ResultEnum.PARAM_ERROR, "存在无法按顺序发布的循环引用，请检查 " + String.join(" → ", cycle) + " → " + current);
            }
            for (var member : ready) {
                keys.remove(key.apply(member));
                pending.remove(member);
                order.add(member);
            }
        }
        return order;
    }
}
