package sm.domain.sys.development.billdesign.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillHistoryForm;
import sm.domain.sys.development.billdesign.model.vo.BillDesignVO;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;
import sm.domain.sys.development.billdesign.service.BillHistoryService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class BillHistoryController {
    private final BillHistoryService service;

    @PostMapping("/sys/development/bill-design/history")
    @SaCheckPermission(BillDesignPermission.DETAIL)
    public Result<BillHistoryVO> history(@RequestBody BillDesignForm request) {
        return Result.success(service.history(request.objectKey()));
    }

    @PostMapping("/sys/development/bill-design/historyPreview")
    @SaCheckPermission(BillDesignPermission.DETAIL)
    public Result<BillHistoryVO.Preview> historyPreview(@Valid @RequestBody BillHistoryForm.Preview request) {
        return Result.success(service.preview(request));
    }

    @PostMapping("/sys/development/bill-design/historyCandidate")
    @SaCheckPermission(BillDesignPermission.DETAIL)
    public Result<BillDesignVO> historyCandidate(@Valid @RequestBody BillHistoryForm request) {
        return Result.success(service.candidate(request));
    }

    @PostMapping("/sys/development/bill-design/restoreHistory")
    @SaCheckPermission({BillDesignPermission.DETAIL, BillDesignPermission.SAVE})
    public Result<BillDesignVO> restoreHistory(@Valid @RequestBody BillHistoryForm request) {
        return Result.success(service.restore(request));
    }
}
