package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillOperationLog;
import sm.domain.sys.development.billdesign.contract.BillWriteback;
import sm.domain.sys.development.common.PluginActivity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 两种入口只决定执行身份、版本和防重范围，规则解析、映射与目标写入共用同一条路径。 */
@Component
@RequiredArgsConstructor
class PushExecution {
    private final BillOperationLog operations;
    private final BillObjectGateway gateway;
    private final BillWriteback writeback;
    private final ConversionPlanning planning;
    private final ConversionPlugins plugins;
    private final PushLedger ledger;
    private final BillPushMapper mapper;

    record Origin(long orgId, long userId, long ruleId, int publishedVersion, LocalDate businessDate, String requestId, Long workflowInstanceId) {
    }

    record Candidate(BillDraft draft, Map<String, List<Long>> rowSources, List<BillOperationLog.Sample> samples) {
        Candidate(BillDraft draft, Map<String, List<Long>> rowSources) {
            this(draft, rowSources, List.of());
        }
    }

    // 正式落单须在源单排他锁（代码单据为规则事务锁）内再次核对。两种入口共享同一有效下游口径。
    boolean available(ConversionSnapshot snapshot, long orgId, long id, long ruleId) {
        return snapshot.rule().allowRepeat() || !mapper.active(orgId, snapshot.source().objectKey(), id, ruleId);
    }

    void authorize(ConversionSnapshot snapshot, long sourceId) {
        var source = snapshot.source();
        requireCurrent(source.equals(gateway.authorizedDefinition(source.objectKey(), source.version(), Operation.READ)));
        if (!snapshot.rule().writebacks().isEmpty()) {
            requireWriteback(source, sourceId);
        }
        authorizeTarget(snapshot);
    }

    void requireWriteback(BillDescriptor source, long id) {
        writeback.requireAccess(source.objectKey(), source.version(), id);
    }

    void authorizeTarget(ConversionSnapshot snapshot) {
        var target = snapshot.target();
        requireCurrent(target.equals(gateway.authorizedDefinition(target.objectKey(), target.version(), Operation.CREATE_DRAFT)));
        gateway.authorizedDefinition(target.objectKey(), target.version(), Operation.READ);
    }

    ConversionCompiler.Plan compile(ConversionSnapshot snapshot) {
        var issues = new ArrayList<ConversionIssueVO>();
        var plan = planning.compile(snapshot, List.of(), issues);
        if (!issues.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, issues.getFirst().message());
        }
        return plan;
    }

    Candidate calculate(ConversionSnapshot snapshot, ConversionCompiler.Plan plan, BillDocument source, long orgId, LocalDate date, long ruleId, int version, Map<String, Map<Long, BigDecimal>> quantities) {
        check(plan.matches(source, date), "当前单据不符合下推条件");
        try {
            var host = new ConversionPlugins.Invocation(new PluginActivity.Host(Long.toString(ruleId), version), new ArrayList<>());
            plugins.before(snapshot, source.head().values(), host);
            var calculation = plan.calculate(source, orgId, date, quantities);
            if (!calculation.issues().isEmpty()) {
                throw new BizException(ResultEnum.PARAM_ERROR, calculation.issues().getFirst().message());
            }
            var draft = plugins.after(snapshot, calculation.draft(), new ArrayList<>(calculation.traces()), host);
            return new Candidate(draft, calculation.rowSources(), List.copyOf(host.samples()));
        } catch (ConversionPlugins.PluginFailure failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, failure.issue().message(), failure);
        }
    }

    BillDocument save(Origin origin, BillDocument source, ConversionSnapshot snapshot, ConversionCompiler.Plan plan, Candidate candidate, Map<String, Map<Long, BigDecimal>> quantities) {
        return capture(origin, snapshot.target(), candidate.samples(), trace -> {
            long start = System.nanoTime();
            var created = create(origin, source, snapshot, plan, candidate, quantities, trace);
            trace.phase(new BillOperationLog.Sample("conversion.target", "create", "1", System.nanoTime() - start, true));
            return created;
        });
    }

    <T> T capture(Origin origin, BillDescriptor target, List<BillOperationLog.Sample> samples, java.util.function.Function<BillOperationLog.Recorder, T> write) {
        String rule = "rule." + origin.ruleId() + ".v" + origin.publishedVersion();
        var host = new BillOperationLog.Host(target.objectKey(), target.version(), origin.orgId(), origin.userId(), origin.workflowInstanceId() == null ? "push" : "workflow.push", rule, false);
        return operations.capture(host, samples, write);
    }

    private BillDocument create(Origin origin, BillDocument source, ConversionSnapshot snapshot, ConversionCompiler.Plan plan, Candidate candidate,
            Map<String, Map<Long, BigDecimal>> quantities, BillOperationLog.Recorder trace) {
        var target = snapshot.target();
        var receipt = gateway.createDraftWithReceipt(target.objectKey(), target.version(), candidate.draft(), PushLedger.rowKeys(candidate.rowSources()));
        var created = gateway.read(target.objectKey(), target.version(), receipt.id());
        var linked = ledger.record(origin, source, snapshot, plan, candidate.rowSources(), receipt, created, quantities);
        // 重放在进入写事务前已被识别，只有本次真正新建的目标执行关联写后回调。
        plugins.linked(snapshot, created.head().values(), linked, trace);
        return created;
    }

    private static void requireCurrent(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "单据定义已经变化，请核对转换规则绑定");
        }
    }
}
