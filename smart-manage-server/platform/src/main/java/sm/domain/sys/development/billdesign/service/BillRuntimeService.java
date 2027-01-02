package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowSubmission;

@Slf4j
@Service
@RequiredArgsConstructor
public class BillRuntimeService {
    private final BillRuntimeTxService tx;
    private final BillExecutionTxService executions;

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

    public BillActionResultVO previewAction(BillExecuteForm request) {
        return tx.previewAction(request, null);
    }

    public List<BillActionResultVO> previewBatch(BillActionBatchForm request) {
        var results = new ArrayList<BillActionResultVO>();
        for (var form : batchCommands(request)) {
            try {
                results.add(tx.previewAction(form, request.batchMode()));
            } catch (BizException failure) {
                if (!"EACH".equals(request.batchMode()) || failure.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
                    throw failure;
                }
                results.add(new BillActionResultVO(form.id(), null, false, failure.getMsg(), List.of()));
            }
        }
        return List.copyOf(results);
    }

    @BizLog(value = "执行自定义单据操作", recordRequest = false)
    public String execute(BillExecuteForm request) {
        return executeCommands(List.of(request), null).getFirst().id().toString();
    }

    private static List<BillExecuteForm> batchCommands(BillActionBatchForm request) {
        var records = request.records();
        BillChecks.check(records != null && !records.isEmpty() && records.size() <= 100
                && records.stream().allMatch(item -> item != null && item.id() != null && item.version() != null)
                && records.stream().map(BillActionBatchForm.Item::id).distinct().count() == records.size(), "请选择1至100张不同的单据");
        BillChecks.check(request.batchMode() != null && Set.of("EACH", "GROUP").contains(request.batchMode()), "请指定批量提交方式");
        return records.stream().map(item -> new BillExecuteForm(request.objectKey(), request.publishedVersion(),
                request.expectedOrgId(), item.id(), item.version(), request.command())).toList();
    }

    @BizLog(value = "批量执行自定义单据操作", recordRequest = false, recordResponse = false)
    public BillActionBatchVO executeBatch(BillActionBatchForm request) {
        var commands = batchCommands(request);
        if ("GROUP".equals(request.batchMode())) {
            return new BillActionBatchVO(executeCommands(commands, "GROUP"));
        }
        // 逐单提交由非事务入口依次调用代理，禁止误加入外部事务导致某次失败回滚全部已报告成功的单据。
        BillChecks.check(!TransactionSynchronizationManager.isActualTransactionActive(), "逐单操作必须在独立入口发起");
        var results = new ArrayList<BillActionResultVO>();
        boolean stopped = false;
        for (var command : commands) {
            if (!stopped) {
                var row = executeCommands(List.of(command), "EACH", !results.isEmpty()).getFirst();
                results.add(row);
                stopped = row.executionId() == null;
            } else {
                results.add(new BillActionResultVO(command.id(), null, false, "批量操作已中止，未执行", List.of()));
            }
        }
        return new BillActionBatchVO(List.copyOf(results));
    }

    private List<BillActionResultVO> executeCommands(List<BillExecuteForm> forms, String mode) {
        return executeCommands(forms, mode, false);
    }

    private List<BillActionResultVO> executeCommands(List<BillExecuteForm> forms, String mode, boolean partial) {
        var runs = forms.stream().map(ignored -> new BillExecution()).toList();
        try {
            return tx.executeActions(forms, mode, runs);
        } catch (RuntimeException failure) {
            // 仅在原事务已确认回滚后另行记失败。未知提交结果必须由调用人刷新核对。
            boolean rollback = runs.stream().anyMatch(BillExecution::rolledBack);
            if (rollback && !TransactionSynchronizationManager.isActualTransactionActive()) {
                try {
                    executions.recordFailures(runs, failure instanceof BizException ? "业务校验未通过" : "执行异常");
                } catch (RuntimeException loggingFailure) {
                    log.error("单据操作失败记录未写入 执行标识={} 异常类型={}", runs.getFirst().id, loggingFailure.getClass().getSimpleName());
                }
            }
            if ("EACH".equals(mode) && rollback) {
                String message = failure instanceof BizException business && business.getCode() == ResultEnum.PARAM_ERROR.getCode()
                        ? business.getMsg()
                        : "执行失败，当前单据已回滚";
                return List.of(new BillActionResultVO(forms.getFirst().id(), runs.getFirst().id, false, message, List.of()));
            }
            if (partial && !runs.getFirst().started() && failure instanceof BizException) {
                // 前面已有独立结果。发布版或权限在批次中途变化时保留回执并停止后续写入。
                return List.of(new BillActionResultVO(forms.getFirst().id(), null, false, "操作不可用，请刷新后核对版本和权限", List.of()));
            }
            throw failure;
        }
    }

    @BizLog(value = "删除业务单据", recordRequest = false)
    public String delete(BillCommandForm request) {
        return tx.delete(request);
    }
}
