package sm.domain.sys.base.billdesign.controller;

import java.util.List;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.billdesign.constant.BillDesignPermission;
import sm.domain.sys.base.billdesign.contract.BillDescriptor;
import sm.domain.sys.base.billdesign.model.form.BillDesignForm;
import sm.domain.sys.base.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.base.billdesign.model.vo.BillDesignVO;
import sm.domain.sys.base.billdesign.service.BillDesignService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class BillDesignController {
    private final BillDesignService service;
    @PostMapping("/sys/base/bill-design/list")
    @SaCheckPermission(BillDesignPermission.LIST)
    public Result<List<BillDesignVO>> list() {
        return Result.success(service.list());
    }

    @PostMapping("/sys/base/bill-design/catalog")
    @SaCheckPermission(BillDesignPermission.CATALOG)
    public Result<BillCatalogVO> catalog() {
        return Result.success(service.catalog());
    }

    @PostMapping("/sys/base/bill-design/describe")
    @SaCheckPermission(BillDesignPermission.DETAIL)
    public Result<BillDescriptor> describe(@RequestBody BillDesignForm request) {
        return Result.success(service.describe(request));
    }

    @PostMapping("/sys/base/bill-design/detail")
    @SaCheckPermission(BillDesignPermission.DETAIL)
    public Result<BillDesignVO> detail(@RequestBody BillDesignForm request) {
        return Result.success(service.detail(request));
    }

    @PostMapping("/sys/base/bill-design/save")
    @SaCheckPermission(BillDesignPermission.SAVE)
    public Result<BillDesignVO> save(@RequestBody BillDesignForm request) {
        return Result.success(service.save(request));
    }

    @PostMapping("/sys/base/bill-design/plan")
    @SaCheckPermission(BillDesignPermission.PLAN)
    public Result<List<String>> plan(@RequestBody BillDesignForm request) {
        return Result.success(service.plan(request));
    }

    @PostMapping("/sys/base/bill-design/publish")
    @SaCheckPermission(BillDesignPermission.PUBLISH)
    public Result<BillDesignVO> publish(@RequestBody BillDesignForm request) {
        return Result.success(service.publish(request));
    }
}
