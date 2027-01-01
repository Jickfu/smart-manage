package sm.domain.sys.development.report.service;

import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.HomeDesignVO;
import sm.domain.sys.development.report.model.vo.ReportDesignVO;

import static sm.domain.sys.development.report.service.ReportChecks.bind;
import static sm.domain.sys.development.report.service.ReportChecks.check;
import static sm.domain.sys.development.report.service.ReportChecks.current;
import static sm.domain.sys.development.report.service.ReportChecks.layout;
import static sm.domain.sys.development.report.service.ReportChecks.validate;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class ReportDesignTxService {
    private final ReportStore store;
    private final ReportWriter writer;
    private final BillObjectGateway bills;
    private final SolutionOwnership ownership;
    private final WorkspaceGrouping grouping;

    private ReportDefinition resolve(ReportDefinition model, ReportStore.State state) {
        var source = bills.lockDefinition(model.objectKey(), model.sourceVersion());
        var definition = bind(model, source);
        writer.catalog(definition, state, null, true);
        return definition;
    }

    public ReportDesignVO save(ReportForms.Save form) {
        String app = validate(form.definition());
        String key = form.definition().reportKey();
        writer.lock(key);
        var state = store.find(key);
        if (form.id() == null) {
            check(form.version() == null && state == null, "报表编码已被占用或新建参数无效");
        } else {
            current(state != null && form.id() == state.id() && Objects.equals(form.version(), state.version()));
            check(form.workspaceGroupId() == null, "已保存报表请从应用开发调整分组");
        }
        var result = writer.save(resolve(form.definition(), state), state, false);
        if (form.workspaceGroupId() != null) {
            grouping.assign(app, "REPORT", Long.toString(result.id()), form.workspaceGroupId());
        }
        return result;
    }

    public ReportDesignVO publish(ReportForms.Publish form) {
        String key = store.open(form.application(), form.id()).draft().reportKey();
        // 首页可引用最新发布指标。先锁首页再锁报表，避免同时删指标和新增合计卡造成悬空引用。
        writer.lockHome(form.application());
        writer.lock(key);
        var state = store.find(key);
        current(state != null && Objects.equals(form.version(), state.version()));
        ownership.requireLocalPublication("REPORT", key);
        var model = resolve(state.draft(), state);
        check(!model.equals(state.released()), "报表没有待发布的修改");
        var home = store.home(form.application()).released();
        if (home != null && model.fieldId() == null) {
            check(home.cards().stream().noneMatch(card -> key.equals(card.reportKey()) && "TOTAL".equals(card.kind())), "首页仍使用本报表的合计指标，请先调整并发布首页");
        }
        return writer.save(model, state, true);
    }

    public HomeDesignVO saveHome(ReportForms.SaveHome form) {
        String app = form.application();
        writer.lockHome(app);
        var state = store.home(app);
        current(Objects.equals(form.version(), state.version()));
        return writer.saveHome(app, layout(app, form.definition(), writer.reports(app)), state, false);
    }

    public HomeDesignVO publishHome(ReportForms.PublishHome form) {
        String app = form.application();
        writer.lockHome(app);
        var state = store.home(app);
        current(state.version() > 0 && Objects.equals(form.version(), state.version()));
        ownership.requireLocalPublication("HOME", app);
        check(!state.draft().equals(state.released()), "首页没有待发布的修改");
        return writer.saveHome(app, layout(app, state.draft(), writer.reports(app)), state, true);
    }
}
