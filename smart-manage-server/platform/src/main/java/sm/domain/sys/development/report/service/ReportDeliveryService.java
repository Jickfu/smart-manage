package sm.domain.sys.development.report.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.common.DraftConflict;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery;

import static sm.domain.sys.development.report.service.ReportChecks.bind;
import static sm.domain.sys.development.report.service.ReportChecks.check;
import static sm.domain.sys.development.report.service.ReportChecks.current;
import static sm.domain.sys.development.report.service.ReportChecks.layout;

/** 安装方在事务中锁住成员后重新预检。交付只改变设计与发布目录，不携带角色或单据数据。 */
@Component
@RequiredArgsConstructor
class ReportDeliveryService implements ReportDelivery {
    private final ReportStore store;
    private final ReportWriter writer;
    private final sm.domain.sys.development.billdesign.contract.BillObjectGateway bills;
    private final sm.domain.sys.development.billdesign.contract.BillProjection projection;

    @Override
    public BillDescriptor codeSource(ReportDefinition report) {
        var descriptor = bills.describeCodeBill(report.objectKey());
        check(report.lines() != null && descriptor.version() == report.sourceVersion() && projection.supports(descriptor), "代码来源缺少对应版本或批量投影：" + report.objectKey());
        return descriptor;
    }

    @Override
    public List<ReportDefinition> dependingOn(Set<String> rules) {
        return store.dependingOn(rules);
    }

    @Override
    public List<String> printLabels(String key, int version) {
        var report = find(key);
        current(report != null && report.version() == version);
        var definition = report.definition();
        var source = bills.lockDefinition(definition.objectKey(), definition.sourceVersion());
        if (definition.lines() != null) {
            return ReportLines.outputColumns(definition, source).stream().map(field -> field.title()).toList();
        }
        String group = "MONTH".equals(definition.grouping()) ? "业务月份" : "单据状态";
        return definition.fieldId() == null ? List.of(group, "单据数") : List.of(group, "单据数", "合计" + java.util.Objects.toString(definition.unit(), ""));
    }

    @Override
    public List<Published<ReportDefinition>> published() {
        return store.published();
    }

    @Override
    public Published<ReportDefinition> find(String reportKey) {
        var state = store.find(reportKey);
        return state == null ? null : state.publication();
    }

    @Override
    public Published<HomeLayout> home(String application) {
        return store.home(application).publication();
    }

    @Override
    public Plan<ReportDefinition> plan(ReportDefinition report, BillDescriptor source, String creatingApplication) {
        var definition = bind(report, source);
        var state = store.find(report.reportKey());
        writer.catalog(definition, state, creatingApplication, false);
        return next(report.reportKey(), state != null, state == null ? null : state.publication(), definition);
    }

    @Override
    public Plan<HomeLayout> planHome(String application, HomeLayout home, Map<String, ReportDefinition> reports) {
        var state = store.home(application);
        return next(application + " 首页", state.version() != 0, state.publication(), layout(application, home, reports));
    }

    @Override
    public Plan<ReportDefinition> planDraft(String key, BillDescriptor source) {
        var state = store.find(key);
        check(state != null, "报表草稿不存在：" + key);
        var definition = bind(state.draft(), source == null ? codeSource(state.draft()) : source);
        writer.catalog(definition, state, null, false);
        return revision(state.publication(), definition);
    }

    @Override
    public Plan<HomeLayout> planHomeDraft(String application, Map<String, ReportDefinition> reports) {
        var state = store.home(application);
        check(state.version() > 0, "未找到首页草稿");
        return revision(state.publication(), layout(application, state.draft(), reports));
    }

    @Override
    public void publishDraft(Plan<ReportDefinition> plan) {
        publish(plan, true);
    }

    private void publish(Plan<ReportDefinition> plan, boolean localDraft) {
        ReportWriter.transaction();
        var expected = plan.definition();
        var state = store.find(expected.reportKey());
        current(!localDraft || state != null);
        var actual = writer.resolve(localDraft ? state.draft() : expected, expected.sourceVersion(), state);
        var previous = state == null ? null : state.publication();
        current(plan.equals(localDraft ? revision(previous, actual) : next(expected.reportKey(), state != null, previous, actual)));
        if (plan.version() != plan.previousVersion()) {
            writer.save(actual, state, true);
        }
    }

    @Override
    public void publishHomeDraft(String application, Plan<HomeLayout> plan) {
        ReportWriter.transaction();
        var state = store.home(application);
        current(plan.equals(planHomeDraft(application, writer.reports(application))));
        if (plan.version() != plan.previousVersion()) {
            writer.saveHome(application, plan.definition(), state, true);
        }
    }

    private static <T> Plan<T> next(String key, boolean exists, Published<T> released, T incoming) {
        DraftConflict.require(!exists || released != null && !released.changed(), released == null ? 0 : released.version(), "存在现场未发布修改，请先处理：" + key);
        return revision(released, incoming);
    }

    private static <T> Plan<T> revision(Published<T> released, T incoming) {
        if (released == null) {
            return new Plan<>(0, null, 1, incoming);
        }
        return new Plan<>(released.version(), released.definition(), released.version() + (released.definition().equals(incoming) ? 0 : 1), incoming);
    }

    @Override
    public List<String> affected(Set<String> objectKeys) {
        return store.affected(objectKeys);
    }

    @Override
    public void lock(Set<String> reportKeys, String homeApplication) {
        writer.lockDelivery(reportKeys, homeApplication);
    }

    @Override
    public void install(Plan<ReportDefinition> plan) {
        publish(plan, false);
    }

    @Override
    public void installHome(String application, Plan<HomeLayout> plan) {
        ReportWriter.transaction();
        var state = store.home(application);
        current(plan.equals(next(application, state.version() != 0, state.publication(), layout(application, plan.definition(), writer.reports(application)))));
        if (plan.version() != plan.previousVersion()) {
            writer.saveHome(application, plan.definition(), state, true);
        }
    }
}
