package sm.domain.sys.development.billdesign.controller;

import java.util.List;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.billdesign.model.vo.BillDesignVO;
import sm.domain.sys.development.billdesign.model.vo.BillFieldAccessVO;
import sm.domain.sys.development.billdesign.model.vo.BillPublicationVO;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillFieldAccessService;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class BillDesignController {
    private final BillDesignService service;
    private final BillObjectCatalogService objects;
    private final BillFieldAccessService fields;

    @PostMapping("/sys/development/bill-design/fieldAccess")
    @SaCheckPermission(BillDesignPermission.FIELD_ACCESS)
    public Result<BillFieldAccessVO> fieldAccess(@RequestBody BillDesignForm request) {
        return Result.success(fields.detail(request.objectKey()));
    }

    @PostMapping("/sys/development/bill-design/saveFieldAccess")
    @SaCheckPermission(BillDesignPermission.SAVE_FIELD_ACCESS)
    public Result<BillFieldAccessVO> saveFieldAccess(@RequestBody BillFieldAccessForm request) {
        return Result.success(fields.save(request));
    }

    @PostMapping("/sys/development/bill-design/list")
    @SaCheckPermission(BillDesignPermission.LIST)
    public Result<List<BillDesignVO>> list() {
        return Result.success(service.list());
    }

    @PostMapping("/sys/development/bill-design/catalog")
    @SaCheckPermission(BillDesignPermission.CATALOG)
    public Result<BillCatalogVO> catalog() {
        return Result.success(service.catalog());
    }

    @PostMapping("/sys/development/bill-design/describe")
    @SaCheckPermission(BillDesignPermission.DETAIL)
    public Result<BillDescriptor> describe(@RequestBody BillDesignForm request) {
        return Result.success(objects.describe(request.objectKey()));
    }

    @PostMapping("/sys/development/bill-design/detail")
    @SaCheckPermission(BillDesignPermission.DETAIL)
    public Result<BillDesignVO> detail(@RequestBody BillDesignForm request) {
        return Result.success(service.detail(request));
    }

    @PostMapping("/sys/development/bill-design/save")
    @SaCheckPermission(BillDesignPermission.SAVE)
    public Result<BillDesignVO> save(@RequestBody BillDesignForm request) {
        return Result.success(service.save(request));
    }

    @PostMapping("/sys/development/bill-design/plan")
    @SaCheckPermission(BillDesignPermission.PLAN)
    public Result<List<String>> plan(@RequestBody BillDesignForm request) {
        return Result.success(service.plan(request));
    }

    @PostMapping("/sys/development/bill-design/evolution")
    @SaCheckPermission(BillDesignPermission.PLAN)
    public Result<BillEvolution> evolution(@RequestBody BillDesignForm request) {
        return Result.success(service.evolution(request));
    }

    @PostMapping("/sys/development/bill-design/receipt")
    @SaCheckPermission(BillDesignPermission.PUBLISH)
    public Result<BillPublicationVO> receipt(@RequestBody BillDesignForm request) {
        return Result.success(service.receipt(request));
    }

    @PostMapping("/sys/development/bill-design/receipts")
    @SaCheckPermission(BillDesignPermission.PUBLISH)
    public Result<List<BillPublicationVO>> receipts(@RequestBody BillDesignForm request) {
        return Result.success(service.receipts(request));
    }

    @PostMapping("/sys/development/bill-design/publish")
    @SaCheckPermission(BillDesignPermission.PUBLISH)
    public Result<BillDesignVO> publish(@RequestBody BillDesignForm request) {
        return Result.success(service.publish(request));
    }
}
