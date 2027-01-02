package sm.domain.sys.development.billprint.service;

import java.util.HashSet;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.billdesign.contract.BillProjection;
import sm.domain.sys.development.billprint.model.form.PrintForms;
import sm.domain.sys.development.billprint.model.vo.PrintDesignVO;
import sm.domain.sys.development.report.contract.ReportTable;
import sm.domain.sys.development.report.service.ReportQueryService;
import sm.system.json.CommandFingerprint;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billprint.service.PrintStore.check;
import static sm.domain.sys.development.billprint.service.PrintStore.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class PrintTxService {
    private final PrintStore store;
    private final BillProjection projection;
    private final ReportQueryService queries;
    private final sm.domain.sys.development.report.contract.ReportDelivery reports;
    private final SolutionOwnership ownership;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final CurrentUserContext user;

    public PrintDesignVO save(PrintForms.Draft request) {
        var template = request.definition();
        check(template != null, "请提供打印模板");
        if (request.restoreVersion() != null) {
            return store.restore(template, request.version(), request.restoreVersion());
        }
        var state = store.lockForSave(template);
        current(state == null ? request.version() == 0 : state.version() == request.version());
        return store.save(template, state, false);
    }

    public PrintDesignVO publish(PrintForms.Publish request) {
        var state = store.lockForPublish(request.key());
        current(state != null && state.version() == request.version());
        ownership.requireLocalPublication("PRINT", request.key());
        check(!state.draft().equals(state.released()), "模板没有待发布修改");
        return store.save(state.draft(), state, true);
    }

    public PrintDocument sample(PrintForms.Draft request) {
        var template = request.definition();
        var source = store.validateLocal(template);
        return PrintDocument.sample(template, source, template.report() ? reports.printLabels(template.sourceKey(), template.sourceVersion()) : List.of());
    }

    record Snapshot(long org, PrintDocument print, ReportTable table) {
        String digest() {
            return CommandFingerprint.of(this);
        }
    }

    /** 在一致事务中获取所有值，再释放定义锁和单据锁，字体、绘图和文件存储均在事务外执行。 */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.REPEATABLE_READ, timeout = 15)
    public Snapshot snapshot(PrintForms.Output request) {
        long org = user.getOrgId();
        if ("XLSX".equals(request.format())) {
            check(request.report() != null && request.ids() == null && request.template() == null, "请选择报表导出范围");
            return new Snapshot(org, null, PrintDocument.table(queries.forExport(request.report())));
        }
        check("PDF".equals(request.format()), "输出格式无效");
        var template = store.runtime(request.template(), request.version());
        if (template.report()) {
            check(request.report() != null && request.report().query() != null && request.ids() == null &&
                    template.sourceKey().equals(request.report().query().reportKey()) && template.sourceVersion() == request.report().version(), "打印模板和报表版本不一致");
            return new Snapshot(org, PrintDocument.report(template, queries.forPrint(request.report())), null);
        }
        check(request.report() == null && request.ids() != null && !request.ids().isEmpty() && request.ids().stream().allMatch(id -> id != null && id > 0), "请先选择已保存的单据");
        var fields = new HashSet<>(template.head());
        fields.addAll(template.columns());
        fields.addAll(template.children());
        var result = projection.load(template.sourceKey(), template.sourceVersion(), fields, new BillProjection.Range(null, null, java.util.Set.of(), request.ids()));
        PrintStore.validate(template, result.descriptor(), null);
        return new Snapshot(org, PrintDocument.bills(template, result), null);
    }

    public void discard(long id) {
        jdbc.update("DELETE FROM t_sys_output_access WHERE artifact_id=?", id);
    }

    public void register(long id, PrintForms.Output request, Snapshot snapshot) {
        current(snapshot.org() == user.getOrgId());
        jdbc.update("INSERT INTO t_sys_output_access(artifact_id,org_id,request,digest) VALUES(?,?,?,?)", id, snapshot.org(), json.writeValueAsString(request), snapshot.digest());
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.REPEATABLE_READ, timeout = 15)
    public void authorize(long id) {
        record Guard(PrintForms.Output request, String digest) {
        }
        var rows = jdbc.query("SELECT request,digest FROM t_sys_output_access WHERE artifact_id=? AND org_id=?",
                (row, index) -> new Guard(json.readValue(row.getString(1), PrintForms.Output.class), row.getString(2)), id, user.getOrgId());
        check(rows.size() == 1, "输出文件与当前组织不匹配或已过期");
        var guard = rows.getFirst();
        current(guard.digest().equals(snapshot(guard.request()).digest()));
    }
}
