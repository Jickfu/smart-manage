package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.converter.BillConversionConverter;
import sm.domain.sys.development.billconversion.mapper.BillConversionMapper;
import sm.domain.sys.development.billconversion.model.entity.BillConversionEntity;
import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.ConversionIdForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPageForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.form.ConversionValidateForm;
import sm.domain.sys.development.billconversion.model.vo.ConversionFileVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionPageVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionPluginVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionTraceVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionVO;
import sm.domain.sys.development.billconversion.model.vo.SimulationVO;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.common.PluginActivity;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillConversionService {
    private final BillConversionMapper mapper;
    private final BillConversionConverter converter;
    private final JsonMapper json;
    private final BillConversionTxService tx;
    private final ConversionPlugins plugins;
    private final ConversionSimulation simulation;

    public ConversionPageVO listPage(ConversionPageForm request) {
        check(request.pageNum() > 0 && request.pageSize() > 0 && request.pageSize() <= 100, "请核对页码和每页数量");
        var page = mapper.summaries(new Page<>(request.pageNum(), request.pageSize()), request);
        return new ConversionPageVO(page.getTotal(), page.getRecords().stream().map(converter::toSummary).toList(), mapper.routes());
    }

    public ConversionVO detail(ConversionIdForm request) {
        check(request.id() != null, "请选择规则");
        var entity = mapper.selectById(request.id());
        check(entity != null, "转换规则不存在");
        ConversionFileVO released = null;
        if (entity.getPublishedVersion() > 0 && Boolean.TRUE.equals(entity.getChanged())) {
            var publication = mapper.publication(entity.getNumber());
            check(publication != null && publication.publishedVersion() == entity.getPublishedVersion() && publication.definition() != null,
                    "规则发布版本已变化或缺少正式快照，请重新核对");
            var original = json.readValue(publication.definition(), ConversionSnapshot.class);
            released = new ConversionFileVO(publication.number(), publication.name(), original.rule(), original.source(), original.target());
        }
        var draft = json.readValue(entity.getDraft(), ConversionSnapshot.class);
        return converter.toVO(entity, draft.rule(), draft.source(), draft.target(), released);
    }

    public List<ConversionPluginVO> catalog() {
        return plugins.catalog();
    }

    public PluginActivity.Sample recentPlugin(PluginActivity.Host host, String binding) {
        return plugins.activity.recent(host, binding);
    }

    @BizLog(value = "保存单据转换规则", recordRequest = false, recordResponse = false)
    public ConversionVO save(ConversionSaveForm request) {
        return assembleDetail(tx.save(request));
    }

    @BizLog(value = "发布单据转换规则", recordRequest = false, recordResponse = false)
    public ConversionVO publish(ConversionPublishForm request) {
        return assembleDetail(tx.publish(request));
    }

    public List<ConversionIssueVO> validate(ConversionValidateForm request) {
        return tx.validate(request.rule());
    }

    public ConversionFileVO validateFile(ConversionFileForm request) {
        ConversionWriter.checkIdentity(request.number(), request.name());
        return tx.validateFile(request);
    }

    public BillPage sourcePage(ConversionSourceForm request) {
        return tx.sourcePage(request);
    }

    public BillReferencePage constantPage(ConversionConstantForm request) {
        return tx.constantPage(request);
    }

    public SimulationVO simulate(ConversionSimulationForm request) {
        var input = tx.load(request);
        if (!input.issues().isEmpty()) {
            return ConversionSimulation.failed(input.issues());
        }
        var result = evaluate(request, input);
        // 不适用、跳过插件和求值失败也可能反映源单内容。已取数的试算在返回任何结果前都要复核授权和快照。
        try {
            var prepared = tx.prepare(request, input, result.draft());
            return result.diagnostic() != null ? result.diagnostic() : simulation.complete(input.snapshot(), result.draft(), result.traces(), plugins.reportSkipped(input.snapshot(), prepared));
        } catch (BizException failure) {
            return failed(failure);
        }
    }

    private record Evaluation(BillDraft draft, List<ConversionTraceVO> traces, SimulationVO diagnostic) {
        Evaluation(SimulationVO diagnostic) {
            this(null, List.of(), diagnostic);
        }
    }

    private Evaluation evaluate(ConversionSimulationForm request, BillConversionTxService.Input input) {
        var snapshot = input.snapshot();
        try {
            if (!input.plan().matches(input.source(), request.businessDate())) {
                return new Evaluation(ConversionSimulation.empty("NOT_APPLICABLE", List.of(), List.of()));
            }
            var skipped = plugins.skipped(snapshot);
            if (!skipped.isEmpty()) {
                return new Evaluation(ConversionSimulation.empty("PARTIAL", List.of(), skipped));
            }
            plugins.before(snapshot, input.source().head().values(), null);
            var result = input.plan().calculate(input.source(), request.expectedOrgId(), request.businessDate());
            if (!result.issues().isEmpty()) {
                return new Evaluation(ConversionSimulation.failed(result.issues()));
            }
            var traces = new ArrayList<>(result.traces());
            var draft = plugins.after(snapshot, result.draft(), traces, null);
            return new Evaluation(draft, traces, null);
        } catch (ConversionPlugins.PluginFailure failure) {
            return new Evaluation(ConversionSimulation.failed(List.of(failure.issue())));
        } catch (BizException failure) {
            return new Evaluation(failed(failure));
        }
    }

    private static SimulationVO failed(BizException failure) {
        if (failure.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
            throw failure;
        }
        return ConversionSimulation.failed(List.of(new ConversionIssueVO("head", null, null, failure.getMsg())));
    }

    private ConversionVO assembleDetail(BillConversionEntity entity) {
        check(entity != null, "转换规则不存在");
        var snapshot = json.readValue(entity.getDraft(), ConversionSnapshot.class);
        return converter.toVO(entity, snapshot.rule(), snapshot.source(), snapshot.target(), null);
    }
}
