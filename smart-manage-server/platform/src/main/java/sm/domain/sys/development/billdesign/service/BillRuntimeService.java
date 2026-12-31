package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.model.form.BillApprovalForm;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillTreeForm;
import sm.domain.sys.development.billdesign.model.form.MasterDataStateForm;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.system.aop.log.BizLog;
import sm.system.response.PageData;
import sm.system.workflow.WorkflowSubmission;

@Service
@RequiredArgsConstructor
public class BillRuntimeService {
    private final BillRuntimeTxService tx;

    public BillRuntimeVO definition(BillCommandForm request) {
        return tx.definition(request);
    }

    public PageData<BillRecordVO> listPage(BillListForm request) {
        return tx.listPage(request);
    }

    public BillRecordVO detail(BillCommandForm request) {
        return tx.detail(request);
    }

    public BillTreeVO tree(BillTreeForm request) {
        return tx.tree(request);
    }

    @BizLog("启用基础资料")
    public String enable(MasterDataStateForm request) {
        return tx.setEnabled(request, true);
    }

    @BizLog("停用基础资料")
    public String disable(MasterDataStateForm request) {
        return tx.setEnabled(request, false);
    }

    public List<WorkflowSubmission.Round> workflowRounds(BillCommandForm request) {
        return tx.workflowRounds(request);
    }

    public BillApprovalVO approvalDetail(BillApprovalForm request) {
        return tx.approvalDetail(request, false);
    }

    public BillApprovalVO businessApprovalDetail(BillApprovalForm request) {
        return tx.approvalDetail(request, true);
    }

    public PageData<BillReferenceVO> referenceOptions(BillReferenceForm request) {
        return tx.referenceOptions(request);
    }

    @BizLog(value = "保存业务单据", recordRequest = false)
    public String save(BillSaveForm request) {
        return tx.write(request, false);
    }

    @BizLog(value = "提交业务单据", recordRequest = false)
    public String submit(BillSaveForm request) {
        return tx.write(request, true);
    }

    @BizLog("执行自定义单据操作")
    public String execute(BillExecuteForm request) {
        return tx.execute(request);
    }

    @BizLog(value = "删除业务单据", recordRequest = false)
    public String delete(BillCommandForm request) {
        return tx.delete(request);
    }
}
