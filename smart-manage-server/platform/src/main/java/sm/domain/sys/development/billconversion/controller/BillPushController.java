package sm.domain.sys.development.billconversion.controller;

import java.util.List;

import cn.dev33.satoken.annotation.SaCheckLogin;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billconversion.model.form.DrawOptionsForm;
import sm.domain.sys.development.billconversion.model.form.DrawSourcesForm;
import sm.domain.sys.development.billconversion.model.form.PushAllocationForm;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushOptionsForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;
import sm.domain.sys.development.billconversion.model.vo.DrawOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushBatchVO;
import sm.domain.sys.development.billconversion.model.vo.PushOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushReceiptVO;
import sm.domain.sys.development.billconversion.model.vo.PushRelationVO;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.system.response.PageData;
import sm.system.response.Result;

/** 手工下推的授权取决于两端单据及当前组织，不能沿用管理员设计权限。 */
@RestController
@RequiredArgsConstructor
public class BillPushController {
    private final BillPushService service;

    @PostMapping("/sys/development/bill-push/drawOptions")
    @SaCheckLogin
    public Result<List<DrawOptionVO>> drawOptions(@RequestBody DrawOptionsForm request) {
        return Result.success(service.drawOptions(request));
    }

    @PostMapping("/sys/development/bill-push/drawSources")
    @SaCheckLogin
    public Result<PageData<BillPage.Item>> drawSources(@RequestBody DrawSourcesForm request) {
        return Result.success(service.drawSources(request));
    }

    @PostMapping("/sys/development/bill-push/options")
    @SaCheckLogin
    public Result<List<PushOptionVO>> options(@RequestBody PushOptionsForm request) {
        return Result.success(service.options(request));
    }

    @PostMapping("/sys/development/bill-push/execute")
    @SaCheckLogin
    public Result<PushReceiptVO> execute(@RequestBody PushExecuteForm request) {
        return Result.success(service.execute(request));
    }

    @PostMapping("/sys/development/bill-push/relations")
    @SaCheckLogin
    public Result<List<PushRelationVO>> relations(@RequestBody PushRelationsForm request) {
        return Result.success(service.relations(request));
    }

    @PostMapping("/sys/development/bill-push/batch")
    @SaCheckLogin
    public Result<PushBatchVO> batch(@RequestBody PushBatchForm request) {
        return Result.success(service.batch(request));
    }

    @PostMapping("/sys/development/bill-push/reallocate")
    @SaCheckLogin
    public Result<Boolean> reallocate(@RequestBody PushAllocationForm request) {
        service.reallocate(request);
        return Result.success(true);
    }
}
