package sm.domain.sys.development.billexchange.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.model.form.BillExchangeReceiptForm;
import sm.domain.sys.development.billexchange.model.vo.BillExchangeColumnsVO;
import sm.domain.sys.development.billexchange.model.vo.BillImportResultVO;
import sm.system.aop.log.BizLog;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.storage.FileStoragePurpose;

import static sm.domain.sys.development.billexchange.service.ExchangeTemplate.require;

/** 工作簿读写和文件制品创建均在本模块数据库事务外执行，导入重新核对锁定版本与映射。 */
@Service
@RequiredArgsConstructor
public class BillExchangeService {
    public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private final BillExchangeTxService tx;
    private final JsonMapper json;
    private final ExcelWorkbookService workbooks;
    private final FileArtifactGateway artifacts;

    public BillExchangeColumnsVO columns(BillExchangeForm form) {
        return tx.columns(form);
    }

    public byte[] template(BillExchangeForm form) {
        return workbooks.write("数据", tx.importHeaders(form), List.of());
    }

    @BizLog(value = "导出业务数据", recordRequest = false)
    public FileArtifactReference export(BillExchangeForm form) {
        var report = tx.export(form);
        byte[] content = workbooks.write("数据", report.headers(), report.rows());
        String suffix = form.getLayout() == DataExportLayout.IMPORT_TEMPLATE ? "导入模板" : "导出数据";
        return artifacts.create(FileStoragePurpose.DATA_EXPORT_RESULT, form.getObjectKey() + "-" + suffix + ".xlsx", XLSX, content, Duration.ofHours(24), null);
    }

    @BizLog(value = "业务数据导入核对与执行", recordRequest = false, recordResponse = false)
    public BillImportResultVO importFile(String options, UUID requestId, MultipartFile file, boolean preview) {
        require(options != null && !options.isBlank() && options.length() <= 65536, "请核对导入配置");
        BillExchangeForm form;
        try {
            form = json.readValue(options, BillExchangeForm.class);
        } catch (JacksonException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "导入参数无效");
        }
        return upload(form, requestId, file, preview, false);
    }

    /** 应用初始化使用默认模板。唯一允许沿用已有资料的入口，工作台另行校验应用归属和管理员权限。 */
    public BillImportResultVO initialize(String objectKey, int publishedVersion, long expectedOrgId, UUID requestId, MultipartFile file, boolean preview) {
        var form = new BillExchangeForm();
        form.setObjectKey(objectKey);
        form.setPublishedVersion(publishedVersion);
        form.setExpectedOrgId(expectedOrgId);
        form.setLayout(DataExportLayout.IMPORT_TEMPLATE);
        return upload(form, requestId, file, preview, true);
    }

    private BillImportResultVO upload(BillExchangeForm form, UUID requestId, MultipartFile file, boolean preview, boolean initialization) {
        require(requestId != null, "请提供批次请求标识");
        var headers = tx.importHeaders(form);
        var rows = workbooks.read(ExcelWorkbookService.readUpload(file), headers);
        return tx.execute(form, requestId, headers, rows, preview, initialization);
    }

    public BillImportResultVO result(BillExchangeReceiptForm form) {
        return tx.result(form);
    }
}
