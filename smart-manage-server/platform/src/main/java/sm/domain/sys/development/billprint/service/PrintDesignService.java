package sm.domain.sys.development.billprint.service;

import java.util.List;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.billprint.model.form.PrintForms;
import sm.domain.sys.development.billprint.model.vo.PrintDesignVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class PrintDesignService {
    private final PrintTxService tx;
    private final PdfLayout pdf;
    private final PrintStore store;

    public List<PrintDesignVO> list(PrintForms.Application request) {
        if (request.key() != null) {
            return List.of(store.compare(request.application(), request.key()));
        }
        return store.designs(request.application()).stream().map(PrintStore.State::view).toList();
    }

    @BizLog(value = "保存打印模板", recordRequest = false, recordResponse = false)
    public PrintDesignVO save(PrintForms.Draft request) {
        if (request.restoreVersion() != null) {
            StpUtil.checkPermission(WorkspacePermission.PRINT_TEMPLATES);
        }
        return tx.save(request);
    }

    @BizLog(value = "发布打印模板", recordRequest = false, recordResponse = false)
    public PrintDesignVO publish(PrintForms.Publish request) {
        return tx.publish(request);
    }

    public byte[] preview(PrintForms.Draft request) {
        return pdf.render(tx.sample(request));
    }
}
