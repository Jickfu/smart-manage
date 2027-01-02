package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Choice;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.report.contract.HomeLayout.Card;
import sm.domain.sys.development.report.service.ReportReadinessService;
import sm.domain.sys.development.report.service.ReportReadinessService.Release;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 核对正式报表、首页引用和指定任职的可用性。检查首页时只按运行条件预测，不要求用户另有报表菜单。 */
@Component
@RequiredArgsConstructor
class WorkspaceReportReadiness {
    private final WorkspaceAccess access;
    private final ReportReadinessService reports;
    private final BillReadinessService bills;
    private final UserDataScopeReader scopes;

    List<Choice> inspect(WorkspaceReadinessForm form, long appId, ReadinessSubject subject, List<Item> items, Consumer<ReadinessCheck> menu) {
        var scenario = form.scenario();
        boolean home = scenario == Scenario.HOME;
        boolean query = scenario == Scenario.REPORT || scenario == Scenario.DRILL;
        boolean config = scenario == Scenario.CONFIG && form.objectKey() == null;
        if (home || query) {
            access.require(home ? "HOME" : "REPORT", true);
        } else if (!access.allowed("REPORT", true)) {
            if (config) {
                // 仅说明检查范围，不能从检查结果推断没有查看权的资源是否存在。
                items.add(new Item("REVIEW", "报表与首页", "应用", form.application(), "缺少报表查看权限，报表和首页可能存在未核对的阻断项", "RESOURCES"));
            }
            return List.of();
        }
        var published = reports.reports(form.application());
        var choices = published.stream().map(WorkspaceReportReadiness::choice).toList();
        if (!home && !query && !config) {
            return choices;
        }
        if (query && form.objectKey() == null || form.objectKey() != null && published.stream().noneMatch(item -> item.key().equals(form.objectKey()))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请从当前应用选择已发布报表");
        }
        boolean inspectHome = home || config && access.allowed("HOME", true);
        if (config && !inspectHome) {
            items.add(new Item("REVIEW", "首页编排", "应用", form.application(), "缺少首页编排查看权限，首页可能存在未核对的阻断项", "RESOURCES"));
        }
        var cards = inspectHome ? cards(form, items) : List.<Card>of();
        var keys = cards.stream().map(Card::reportKey).collect(Collectors.toSet());
        var available = new HashSet<String>();
        for (var release : published) {
            if (home && !keys.contains(release.key()) || query && !release.key().equals(form.objectKey())) {
                continue;
            }
            var check = new ReadinessCheck(choice(release), items);
            if (query) {
                menu.accept(check);
            }
            if (checkReport(check, appId, release, subject, scenario, menu)) {
                available.add(release.key());
            }
        }
        var byKey = published.stream().collect(Collectors.toMap(Release::key, item -> item));
        for (var card : cards) {
            var check = new ReadinessCheck(new Choice(card.reportKey(), card.title(), null), items);
            try {
                reports.verifyCard(form.application(), card, byKey.get(card.reportKey()));
                if (!available.contains(card.reportKey())) {
                    check.block("首页卡片", "依赖报表不可用，卡片将隐藏，请核对该报表的检查项", "HOME");
                } else if (subject == null) {
                    check.pass("首页卡片", "已绑定发布报表，实际可见性取决于人员权限", "HOME");
                } else if (subject.active()) {
                    check.pass("首页卡片", "具备通用首页展示条件，统计结果仍受单据读取范围限制", "HOME");
                }
            } catch (BizException failure) {
                check.block("首页卡片", failure.getMsg(), "HOME");
            }
        }
        if (!config && subject == null && (query || !cards.isEmpty())) {
            items.add(new Item("REVIEW", "人员权限", "应用", form.application(), "请选择人员和任职组织核对授权与范围", "USER"));
        }
        return choices;
    }

    private static Choice choice(Release item) {
        return new Choice(item.key(), item.name(), item.id());
    }

    private List<Card> cards(WorkspaceReadinessForm form, List<Item> items) {
        var check = new ReadinessCheck(new Choice(form.application(), "应用首页", null), items);
        try {
            var cards = reports.home(form.application()).cards().stream()
                    .filter(card -> form.objectKey() == null || card.reportKey().equals(form.objectKey())).toList();
            if (cards.isEmpty() && form.scenario() == Scenario.HOME) {
                check.review("首页卡片", form.objectKey() == null ? "通用首页尚未发布报表卡片" : "当前报表未绑定已发布首页卡片", "HOME");
            }
            return cards;
        } catch (BizException failure) {
            check.block("首页编排", failure.getMsg(), "HOME");
            return List.of();
        }
    }

    private boolean checkReport(ReadinessCheck check, long appId, Release release, ReadinessSubject subject, Scenario scenario, Consumer<ReadinessCheck> menu) {
        try {
            var spec = reports.verify(appId, release);
            var orgId = subject == null ? null : subject.orgId();
            var userId = subject == null || !subject.active() || subject.admin() ? null : subject.userId();
            var lines = release.definition().lines();
            var source = lines == null
                    ? bills.inspectStatistic(spec, orgId, userId)
                    : bills.inspectProjection(spec.objectKey(), spec.version(), lines.fields(spec.fieldId()), orgId, userId);
            check.pass("统计来源", "报表版本 " + release.version() + "，来源 " + source.sourceName() + " 版本 " + spec.version(), "REPORT");
            if (subject != null && !subject.active()) {
                return false;
            }
            var findings = new ArrayList<Item>();
            var bill = new ReadinessCheck(new Choice(spec.objectKey(), source.sourceName(), null), findings);
            if (scenario == Scenario.DRILL) {
                // 钻取明细与统计共用查询授权，继续打开源单才需要源单菜单和详情权限。
                menu.accept(bill);
                if (subject != null && !subject.missing(spec.objectKey(), List.of("detail")).isEmpty()) {
                    bill.block("打开源单", "缺少源单详情权限，无法从明细单号打开单据", "ROLE");
                }
            }
            if (subject != null) {
                var grant = new ReadinessCheck(check.object(), findings);
                if (!release.allowed(subject.admin(), subject.grants().keySet())) {
                    grant.block("报表查询", "缺少报表查询权限 query", "ROLE");
                } else {
                    grant.pass("报表查询", "授权来源 " + subject.sources(release.key(), List.of("query")), "USER");
                }
                if (!subject.missing(spec.objectKey(), List.of("listPage")).isEmpty()) {
                    bill.block("来源单据", "缺少源单列表权限 listPage，无法查询报表 " + release.name(), "ROLE");
                } else {
                    bill.pass("来源单据", "列表授权来源 " + subject.sources(spec.objectKey(), List.of("listPage")), "USER");
                }
                if (!source.readable()) {
                    bill.block("合计字段", "报表 " + release.name() + " 的“" + source.metricName() + "”或其依赖字段不可读", "FIELD");
                } else if (source.metricName() != null) {
                    bill.pass("合计字段", "“" + source.metricName() + "”及其依赖字段可读", "FIELD");
                }
                bill.checkScope(scopes, source.policy(), subject, "read", scenario);
            }
            check.items().addAll(findings);
            return findings.stream().noneMatch(item -> "BLOCK".equals(item.status()));
        } catch (BizException failure) {
            check.block("统计来源", failure.getMsg(), "REPORT");
            return false;
        }
    }
}
