package sm.domain.sys.development.billprint.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.fileartifact.contract.OutputAccess;
import sm.domain.sys.development.billprint.model.form.PrintForms;
import sm.domain.sys.development.billprint.model.vo.PrintDesignVO;
import sm.system.aop.log.BizLog;
import sm.system.excel.ExcelWorkbookService;
import sm.system.storage.FileStoragePurpose;

@Service
@RequiredArgsConstructor
public class PrintService implements OutputAccess {
    private final PrintTxService tx;
    private final PdfLayout pdf;
    private final PrintStore store;
    private final FileArtifactGateway artifacts;
    private final ExcelWorkbookService excel;
    private final sm.domain.sys.base.common.helper.UserAuthorizationAccessor permissions;
    private final sm.system.security.context.CurrentUserContext user;

    public List<PrintDesignVO.Choice> choices(PrintForms.Source request) {
        PrintStore.check(sm.domain.sys.development.common.DesignApplications.pageKey(request.key()) && ("BILL".equals(request.purpose()) || "REPORT".equals(request.purpose())), "请核对打印来源");
        if (!user.isAdministrator()) {
            var grants = permissions.permissionNumbers(user.getUserId(), user.getOrgId());
            String prefix = request.key().replace('.', ':') + ":";
            if (!grants.contains(prefix + "print") || !grants.contains(prefix + ("BILL".equals(request.purpose()) ? "detail" : "query"))) {
                return List.of();
            }
        }
        return store.choices(request.key(), request.version(), request.purpose());
    }

    @BizLog(value = "生成报表或打印文件", recordRequest = false, recordResponse = false)
    public FileArtifactReference generate(PrintForms.Output request) {
        var snapshot = tx.snapshot(request);
        boolean printing = snapshot.print() != null;
        byte[] bytes;
        String filename;
        String mime;
        if (printing) {
            bytes = pdf.render(snapshot.print());
            filename = request.template() + ".pdf";
            mime = "application/pdf";
        } else {
            var table = snapshot.table();
            var rows = new ArrayList<List<String>>();
            table.rows().forEach(row -> rows.add(PrintDocument.values(table, row.cells())));
            table.subtotals().forEach(total -> rows.add(PrintDocument.total(table, total)));
            var labels = table.columns().stream().map(column -> column.title()).toList();
            bytes = excel.write("报表", labels, rows);
            filename = request.report().query().reportKey() + ".xlsx";
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }
        // 文件先进入受控用途。未成功登记复核条件的孤立文件不可领取，仍由文件中心到期回收。
        var reference = artifacts.create(FileStoragePurpose.BUSINESS_OUTPUT, filename, mime, bytes, Duration.ofMinutes(15), printing ? 5 : 1);
        tx.register(reference.id(), request, snapshot);
        return reference;
    }

    @Override
    public void discard(long artifactId) {
        tx.discard(artifactId);
    }

    @Override
    public void authorize(long artifactId) {
        tx.authorize(artifactId);
    }
}
