package sm.domain.sys.development.appsolution.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.converter.AppSolutionConverter;
import sm.domain.sys.development.appsolution.mapper.AppSolutionMapper;
import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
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
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

@Slf4j
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class AppSolutionService {
    private final AppSolutionMapper mapper;
    private final AppSolutionConverter converter;
    private final SolutionLedger ledger;
    private final SolutionPlanner planner;
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final AppSolutionTxService tx;
    private final JsonMapper json;
    private final SolutionArchive archive;

    public PageData<SolutionVO> listPage(SolutionPageForm request) {
        var keyword = request.getKeyword() == null ? "" : request.getKeyword().strip();
        var page = mapper.summaries(new Page<>(request.getPageNum(), request.getPageSize()), keyword);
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
                entity.getUpdateTime(), selection.bills(), selection.rules(), ledger.releases(entity.getId()));
    }

    public SolutionCatalogVO catalog() {
        var objects = bills.list().stream().map(item -> new SolutionMemberVO(item.objectKey(), item.name(), item.version(), null, null, item.changed())).toList();
        var conversions = rules.published().stream().map(item -> new SolutionMemberVO(item.number(), item.name(), item.version(), item.sourceKey(), item.targetKey(), item.changed())).toList();
        return new SolutionCatalogVO(objects, conversions);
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
        return ledger.download(request.id(), request.release());
    }

    public SolutionPlanVO plan(SolutionPlanForm request) {
        return planner.plan(archive.read(request.content())).view();
    }

    @BizLog(value = "安装应用方案", recordRequest = false, recordResponse = false)
    public SolutionRunVO install(SolutionInstallForm request) {
        SolutionChecks.uuid(request.requestId());
        check(request.planId() != null && request.planId().matches("[a-f0-9]{64}"), "请先预检方案");
        var bundle = archive.read(request.content());
        try {
            return tx.install(bundle, request.planId(), request.requestId());
        } catch (BizException exception) {
            return tx.failure(bundle, request.planId(), request.requestId(), exception.getMsg());
        } catch (RuntimeException exception) {
            log.error("应用方案安装事务异常，请求 {}，异常类型 {}", request.requestId(), exception.getClass().getName());
            return tx.failure(bundle, request.planId(), request.requestId(), "安装未完成，请核对数据库状态与应用日志后重新预检");
        }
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
