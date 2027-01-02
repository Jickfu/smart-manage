package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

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
import sm.domain.sys.development.billdesign.contract.BillOperationLog;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.system.aop.log.BizLog;
import sm.system.response.PageData;

@Service
@RequiredArgsConstructor
public class BillPushService {
    private final BillPushTxService tx;
    private final PushExecution execution;
    private final PushBatchTxService batchTx;

    public List<DrawOptionVO> drawOptions(DrawOptionsForm request) {
        return tx.drawOptions(request);
    }

    public PageData<BillPage.Item> drawSources(DrawSourcesForm request) {
        return tx.drawSources(request);
    }

    public List<PushOptionVO> options(PushOptionsForm request) {
        return tx.options(request);
    }

    public List<PushRelationVO> relations(PushRelationsForm request) {
        return tx.relations(request);
    }

    @BizLog(value = "下推生成单据", recordRequest = false, recordResponse = false)
    public PushReceiptVO execute(PushExecuteForm request) {
        var input = tx.load(request);
        if (input.replay() != null) {
            return input.replay();
        }
        // 插件和行计算只处理只读快照，不持有业务行锁。正式写入前再次比对已授权快照。
        var candidate = execution.calculate(input.snapshot(), input.plan(), input.source(), request.expectedOrgId(), request.businessDate(), request.ruleId(), request.publishedVersion(), input.quantities());
        return tx.persist(request, input, candidate);
    }

    @BizLog(value = "分组下推与追加", recordRequest = false, recordResponse = false)
    public PushBatchVO batch(PushBatchForm request) {
        var input = batchTx.load(request);
        if (input.replay() != null) {
            return input.replay();
        }
        var splits = new ArrayList<PushGrouping.Split>();
        var samples = new ArrayList<BillOperationLog.Sample>();
        for (var part : request.parts()) {
            var chosen = Map.of(input.detail().rows().source().id(), Map.of(part.rowId(), new BigDecimal(part.quantity())));
            var candidate = execution.calculate(input.snapshot(), input.plan(), input.documents().get(part.id()), request.expectedOrgId(),
                    request.businessDate(), request.ruleId(), request.publishedVersion(), chosen);
            samples.addAll(candidate.samples());
            splits.add(PushGrouping.apply(splits.size() + 1, part, candidate.draft(), input.snapshot(), input.detail()));
        }
        return batchTx.finish(request, input, PushGrouping.groups(input.snapshot(), input.detail(), splits), samples);
    }

    @BizLog(value = "调整合行分配", recordRequest = false, recordResponse = false)
    public void reallocate(PushAllocationForm request) {
        batchTx.reallocate(request);
    }
}
