package sm.domain.sys.development.report.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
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

    private static <T> Plan<T> next(String key, boolean exists, Published<T> released, T incoming) {
        check(!exists || released != null && !released.changed(), "存在现场未发布修改，请先处理：" + key);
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
        ReportWriter.transaction();
        var definition = plan.definition();
        var state = store.find(definition.reportKey());
        current(Objects.equals(plan, next(definition.reportKey(), state != null, state == null ? null : state.publication(), definition)));
        if (plan.version() != plan.previousVersion()) {
            writer.catalog(definition, state, null, true);
            writer.save(definition, state, true);
        }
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
