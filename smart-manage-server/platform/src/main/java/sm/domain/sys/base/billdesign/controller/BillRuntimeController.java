package sm.domain.sys.base.billdesign.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.billdesign.model.form.BillCommandForm;
import sm.domain.sys.base.billdesign.model.form.BillListForm;
import sm.domain.sys.base.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.base.billdesign.model.form.BillSaveForm;
import sm.domain.sys.base.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.base.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.base.billdesign.model.vo.BillRuntimeVO;
import sm.domain.sys.base.billdesign.service.BillRuntimeService;
import sm.system.response.PageData;
import sm.system.response.Result;

/** 各对象独立授权，权限键由事务内读取的发布版本确定。 */
@RestController
@RequiredArgsConstructor
public class BillRuntimeController {
    private final BillRuntimeService service;
    @PostMapping("/sys/base/bill/definition")
    public Result<BillRuntimeVO> definition(@RequestBody BillCommandForm request) {
        return Result.success(service.definition(request));
    }

    @PostMapping("/sys/base/bill/listPage")
    public Result<PageData<BillRecordVO>> listPage(@RequestBody BillListForm request) {
        return Result.success(service.listPage(request));
    }

    @PostMapping("/sys/base/bill/detail")
    public Result<BillRecordVO> detail(@RequestBody BillCommandForm request) {
        return Result.success(service.detail(request));
    }

    @PostMapping("/sys/base/bill/referenceOptions")
    public Result<PageData<BillReferenceVO>> referenceOptions(@RequestBody BillReferenceForm request) {
        return Result.success(service.referenceOptions(request));
    }

    @PostMapping("/sys/base/bill/save")
    public Result<String> save(@RequestBody BillSaveForm request) {
        return Result.success(service.save(request));
    }

    @PostMapping("/sys/base/bill/submit")
    public Result<String> submit(@RequestBody BillSaveForm request) {
        return Result.success(service.submit(request));
    }

    @PostMapping("/sys/base/bill/delete")
    public Result<String> delete(@RequestBody BillCommandForm request) {
        return Result.success(service.delete(request));
    }
}
