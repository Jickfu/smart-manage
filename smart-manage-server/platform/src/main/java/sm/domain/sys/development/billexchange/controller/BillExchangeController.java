package sm.domain.sys.development.billexchange.controller;

import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.model.form.BillExchangeReceiptForm;
import sm.domain.sys.development.billexchange.model.vo.BillExchangeColumnsVO;
import sm.domain.sys.development.billexchange.model.vo.BillImportResultVO;
import sm.domain.sys.development.billexchange.service.BillExchangeService;
import sm.system.response.Result;

/** 登录后由交换入口按当前发布对象逐项复核操作授权、行范围及字段范围。 */
@RestController
@RequiredArgsConstructor
public class BillExchangeController {
    private final BillExchangeService service;

    @PostMapping("/sys/development/bill/exchange/columns")
    public Result<BillExchangeColumnsVO> columns(@RequestBody BillExchangeForm form) {
        return Result.success(service.columns(form));
    }

    @PostMapping("/sys/development/bill/exchange/template")
    public ResponseEntity<byte[]> template(@RequestBody BillExchangeForm form) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(BillExchangeService.XLSX))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''bill-import-template.xlsx")
                .body(service.template(form));
    }

    @PostMapping("/sys/development/bill/exchange/export")
    public Result<FileArtifactReference> export(@RequestBody BillExchangeForm form) {
        return Result.success(service.export(form));
    }

    @PostMapping(value = "/sys/development/bill/exchange/check", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<BillImportResultVO> check(@RequestParam UUID requestId, @RequestParam String options, @RequestParam("file") MultipartFile file) {
        return Result.success(service.importFile(options, requestId, file, true));
    }

    @PostMapping(value = "/sys/development/bill/exchange/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<BillImportResultVO> importFile(@RequestParam UUID requestId, @RequestParam String options, @RequestParam("file") MultipartFile file) {
        return Result.success(service.importFile(options, requestId, file, false));
    }

    @PostMapping("/sys/development/bill/exchange/result")
    public Result<BillImportResultVO> result(@RequestBody BillExchangeReceiptForm form) {
        return Result.success(service.result(form));
    }
}
