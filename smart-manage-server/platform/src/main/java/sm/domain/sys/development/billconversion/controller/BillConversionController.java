package sm.domain.sys.development.billconversion.controller;

import java.util.List;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billconversion.constant.BillConversionPermission;
import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.ConversionIdForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPageForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.form.ConversionValidateForm;
import sm.domain.sys.development.billconversion.model.vo.ConversionFileVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionPageVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionPluginVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionVO;
import sm.domain.sys.development.billconversion.model.vo.SimulationVO;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billdesign.constant.BillObjectPermission;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class BillConversionController {
    private final BillConversionService service;

    @PostMapping("/sys/development/bill-conversion/listPage")
    @SaCheckPermission(BillConversionPermission.LIST_PAGE)
    public Result<ConversionPageVO> listPage(@RequestBody ConversionPageForm request) {
        return Result.success(service.listPage(request));
    }

    @PostMapping("/sys/development/bill-conversion/detail")
    @SaCheckPermission(BillConversionPermission.DETAIL)
    public Result<ConversionVO> detail(@RequestBody ConversionIdForm request) {
        return Result.success(service.detail(request));
    }

    @PostMapping("/sys/development/bill-conversion/save")
    @SaCheckPermission(BillConversionPermission.SAVE)
    public Result<ConversionVO> save(@RequestBody ConversionSaveForm request) {
        return Result.success(service.save(request));
    }

    @PostMapping("/sys/development/bill-conversion/publish")
    @SaCheckPermission(BillConversionPermission.PUBLISH)
    public Result<ConversionVO> publish(@RequestBody ConversionPublishForm request) {
        return Result.success(service.publish(request));
    }

    @PostMapping("/sys/development/bill-conversion/validate")
    @SaCheckPermission(BillConversionPermission.VALIDATE)
    public Result<List<ConversionIssueVO>> validate(@RequestBody ConversionValidateForm request) {
        return Result.success(service.validate(request));
    }

    @PostMapping("/sys/development/bill-conversion/validateFile")
    @SaCheckPermission({BillConversionPermission.VALIDATE, BillConversionPermission.SAVE, BillObjectPermission.DETAIL})
    public Result<ConversionFileVO> validateFile(@RequestBody ConversionFileForm request) {
        return Result.success(service.validateFile(request));
    }

    @PostMapping("/sys/development/bill-conversion/simulate")
    @SaCheckPermission(BillConversionPermission.SIMULATE)
    public Result<SimulationVO> simulate(@RequestBody ConversionSimulationForm request) {
        return Result.success(service.simulate(request));
    }

    @PostMapping("/sys/development/bill-conversion/sourcePage")
    @SaCheckPermission(BillConversionPermission.SOURCE_PAGE)
    public Result<BillPage> sourcePage(@RequestBody ConversionSourceForm request) {
        return Result.success(service.sourcePage(request));
    }

    @PostMapping("/sys/development/bill-conversion/catalog")
    @SaCheckPermission(BillConversionPermission.CATALOG)
    public Result<List<ConversionPluginVO>> catalog() {
        return Result.success(service.catalog());
    }

    @PostMapping("/sys/development/bill-conversion/constantPage")
    @SaCheckPermission(BillConversionPermission.CONSTANT_PAGE)
    public Result<BillReferencePage> constantPage(@RequestBody ConversionConstantForm request) {
        return Result.success(service.constantPage(request));
    }
}
