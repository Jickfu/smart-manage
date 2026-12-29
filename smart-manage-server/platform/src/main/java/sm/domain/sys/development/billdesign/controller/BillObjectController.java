package sm.domain.sys.development.billdesign.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billdesign.constant.BillObjectPermission;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.model.form.BillObjectForm;
import sm.domain.sys.development.billdesign.model.vo.BillObjectVO;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;
import sm.system.response.Result;

/** 只读结构目录不提供任何单据实例的查询与写入接口。 */
@RestController
@RequiredArgsConstructor
public class BillObjectController {
    private final BillObjectCatalogService service;

    @PostMapping("/sys/development/bill-object/list")
    @SaCheckPermission(BillObjectPermission.LIST)
    public Result<List<BillObjectVO>> list() {
        return Result.success(service.list());
    }

    @PostMapping("/sys/development/bill-object/detail")
    @SaCheckPermission(BillObjectPermission.DETAIL)
    public Result<BillDescriptor> detail(@Valid @RequestBody BillObjectForm request) {
        return Result.success(service.describe(request.objectKey()));
    }
}
