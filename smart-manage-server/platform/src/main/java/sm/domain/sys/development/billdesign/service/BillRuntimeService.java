package sm.domain.sys.development.billdesign.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.system.aop.log.BizLog;
import sm.system.response.PageData;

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

    @BizLog(value = "删除业务单据", recordRequest = false)
    public String delete(BillCommandForm request) {
        return tx.delete(request);
    }
}
