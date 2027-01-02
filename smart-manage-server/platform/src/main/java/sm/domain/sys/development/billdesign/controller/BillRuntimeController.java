package sm.domain.sys.development.billdesign.controller;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billdesign.model.form.BillActionBatchForm;
import sm.domain.sys.development.billdesign.model.form.BillApprovalForm;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillTreeForm;
import sm.domain.sys.development.billdesign.model.form.MasterDataStateForm;
import sm.domain.sys.development.billdesign.model.vo.BillActionBatchVO;
import sm.domain.sys.development.billdesign.model.vo.BillActionResultVO;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.response.PageData;
import sm.system.response.Result;
import sm.system.workflow.WorkflowSubmission;

/** 各对象独立授权，权限键由事务内读取的发布版本确定。 */
@RestController
@RequiredArgsConstructor
public class BillRuntimeController {
    private final BillRuntimeService service;
    @PostMapping("/sys/development/bill/definition")
    public Result<BillRuntimeVO> definition(@RequestBody BillCommandForm request) {
        return Result.success(service.definition(request));
    }

    @PostMapping("/sys/development/bill/listPage")
    public Result<PageData<BillRecordVO>> listPage(@RequestBody BillListForm request) {
        return Result.success(service.listPage(request));
    }

    @PostMapping("/sys/development/bill/detail")
    public Result<BillRecordVO> detail(@RequestBody BillCommandForm request) {
        return Result.success(service.detail(request));
    }

    @PostMapping("/sys/development/bill/tree")
    public Result<BillTreeVO> tree(@RequestBody BillTreeForm request) {
        return Result.success(service.tree(request));
    }

    @PostMapping("/sys/development/bill/enable")
    public Result<String> enable(@RequestBody MasterDataStateForm request) {
        return Result.success(service.enable(request));
    }

    @PostMapping("/sys/development/bill/disable")
    public Result<String> disable(@RequestBody MasterDataStateForm request) {
        return Result.success(service.disable(request));
    }

    @PostMapping("/sys/development/bill/workflow-rounds")
    public Result<List<WorkflowSubmission.Round>> workflowRounds(@RequestBody BillCommandForm request) {
        return Result.success(service.workflowRounds(request));
    }

    @PostMapping("/sys/development/bill/approval-detail")
    public Result<BillApprovalVO> approvalDetail(@RequestBody BillApprovalForm request) {
        return Result.success(service.approvalDetail(request));
    }

    @PostMapping("/sys/development/bill/business-approval-detail")
    public Result<BillApprovalVO> businessApprovalDetail(@RequestBody BillApprovalForm request) {
        return Result.success(service.businessApprovalDetail(request));
    }

    @PostMapping("/sys/development/bill/referenceOptions")
    public Result<PageData<BillReferenceVO>> referenceOptions(@RequestBody BillReferenceForm request) {
        return Result.success(service.referenceOptions(request));
    }

    @PostMapping("/sys/development/bill/save")
    public Result<String> save(@RequestBody BillSaveForm request) {
        return Result.success(service.save(request));
    }

    @PostMapping("/sys/development/bill/submit")
    public Result<String> submit(@RequestBody BillSaveForm request) {
        return Result.success(service.submit(request));
    }

    @PostMapping("/sys/development/bill/previewAction")
    public Result<BillActionResultVO> previewAction(@RequestBody BillExecuteForm request) {
        return Result.success(service.previewAction(request));
    }

    @PostMapping("/sys/development/bill/previewBatch")
    public Result<List<BillActionResultVO>> previewBatch(@RequestBody BillActionBatchForm request) {
        return Result.success(service.previewBatch(request));
    }

    @PostMapping("/sys/development/bill/executeBatch")
    public Result<BillActionBatchVO> executeBatch(@RequestBody BillActionBatchForm request) {
        return Result.success(service.executeBatch(request));
    }

    @PostMapping("/sys/development/bill/execute")
    public Result<String> execute(@RequestBody BillExecuteForm request) {
        return Result.success(service.execute(request));
    }

    @PostMapping("/sys/development/bill/delete")
    public Result<String> delete(@RequestBody BillCommandForm request) {
        return Result.success(service.delete(request));
    }
}
