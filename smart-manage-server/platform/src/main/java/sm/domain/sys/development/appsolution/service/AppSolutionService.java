package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.converter.AppSolutionConverter;
import sm.domain.sys.development.appsolution.mapper.AppSolutionMapper;
import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPageForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionCatalogVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionDetailVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionDownloadVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionInstalledVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionMemberVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionRunVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionVO;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.aop.log.BizLog;
import sm.system.response.PageData;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class AppSolutionService {
    private final AppSolutionMapper mapper;
    private final AppSolutionConverter converter;
    private final SolutionLedger ledger;
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final ReportDelivery reports;
    private final AppSolutionTxService tx;
    private final JsonMapper json;
    private final SolutionArchive archive;
    private final SolutionWorkflows workflows;
    private final DirectoryPublication directories;
    private final PrintDelivery prints;

    public PageData<SolutionVO> listPage(SolutionPageForm request) {
        var keyword = request.getKeyword() == null ? "" : request.getKeyword().strip();
        var page = mapper.summaries(new Page<>(request.getPageNum(), request.getPageSize()), keyword, request.getApplication());
        return PageData.of(page.getTotal(), request.getPageNum(), request.getPageSize(), page.getRecords().stream().map(converter::toVO).toList());
    }

    public SolutionDetailVO detail(SolutionIdForm request) {
        check(request.id() != null, "请选择方案");
        return assembleDetail(mapper.selectById(request.id()));
    }

    private SolutionDetailVO assembleDetail(AppSolutionEntity entity) {
        check(entity != null, "方案不存在");
        Selection selection = json.readValue(entity.getMembers(), Selection.class);
        return new SolutionDetailVO(entity.getId(), entity.getVersion(), entity.getNumber(), entity.getName(), entity.getApplication(), entity.getLatest(),
                entity.getUpdateTime(), selection.bills(), selection.rules(), selection.flows(), ledger.releases(entity.getId()), directories.preview(entity, selection), selection.reports(), selection.prints(),
                ledger.publishedVersions(entity.getLineage()));
    }

    public SolutionCatalogVO catalog() {
        var objects = bills.list().stream().map(item -> new SolutionMemberVO(item.objectKey(), item.name(), item.version(),
                null, null, item.changed(), item.objectKind(), item.references(), null, List.of(), null, null, item.workflowEnabled())).toList();
        var conversions = rules.published().stream().map(item -> new SolutionMemberVO(item.number(), item.name(), item.version(),
                item.sourceKey(), item.targetKey(), item.changed(), null, List.of(), item.codeKey(), List.of(), null,
                item.codeKey() == null ? null : item.codeKey().equals(item.sourceKey()) ? item.sourceVersion() : item.targetVersion(), false)).toList();
        var designs = objects.stream().map(SolutionMemberVO::key).collect(java.util.stream.Collectors.toSet());
        var statistics = reports.published().stream().map(item -> {
            var definition = item.definition();
            var lines = definition.lines();
            boolean external = lines != null && !designs.contains(definition.objectKey());
            return new SolutionMemberVO(definition.reportKey(), definition.name(), item.version(), definition.objectKey(), null, item.changed(), null, List.of(),
                    external ? definition.objectKey() : null, lines != null && lines.chain() ? List.of(lines.ruleNumber()) : List.of(), null, external ? definition.sourceVersion() : null, false);
        }).toList();
        var templates = prints.published().stream().map(item -> new SolutionMemberVO(item.definition().key(), item.definition().name(), item.version(),
                item.definition().sourceKey(), null, item.changed(), null, List.of(), null, List.of(), item.definition().purpose(), null, false)).toList();
        var flows = workflows.options(objects);
        List<String> candidates = new ArrayList<>();
        objects.forEach(item -> candidates.add("BILL:" + item.key()));
        conversions.forEach(item -> candidates.add("RULE:" + item.key()));
        statistics.forEach(item -> candidates.add("REPORT:" + item.key()));
        templates.forEach(item -> candidates.add("PRINT:" + item.key()));
        flows.forEach(item -> candidates.add("FLOW:" + item.key()));
        return new SolutionCatalogVO(objects, conversions, flows, statistics, templates, ledger.managedKeys(candidates));
    }

    @BizLog(value = "保存应用方案", recordRequest = false, recordResponse = false)
    public SolutionDetailVO save(SolutionSaveForm request) {
        return assembleDetail(tx.save(request));
    }

    @BizLog(value = "发布应用方案", recordRequest = false, recordResponse = false)
    public SolutionDetailVO publish(SolutionPublishForm request) {
        return assembleDetail(tx.publish(request));
    }

    @BizLog(value = "下载应用方案", recordRequest = false, recordResponse = false)
    public SolutionDownloadVO download(SolutionDownloadForm request) {
        check(request.id() != null, "请选择方案");
        SolutionChecks.release(request.release());
        var artifact = ledger.download(request.id(), request.release());
        return Boolean.TRUE.equals(request.handover()) ? SolutionHandover.describe(archive.parse(artifact.content())) : artifact;
    }

    public SolutionPlanVO plan(SolutionPlanForm request) {
        return tx.plan(archive.read(request.content()));
    }

    public PageData<SolutionInstalledVO> installedPage(SolutionPageForm request) {
        var page = ledger.history(request, true);
        var records = page.getRecords().stream().map(item -> new SolutionInstalledVO(item.number(), item.name(), item.application(), item.release(), item.digest(),
                item.createTime(), item.items())).toList();
        return PageData.of(page.getTotal(), page.getPageNum(), page.getPageSize(), records);
    }

    public PageData<SolutionRunVO> historyPage(SolutionPageForm request) {
        return ledger.history(request, false);
    }
}
