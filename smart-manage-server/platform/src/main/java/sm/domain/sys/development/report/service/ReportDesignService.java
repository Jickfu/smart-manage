package sm.domain.sys.development.report.service;

import java.util.Comparator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billconversion.contract.ConversionStatistics;
import sm.domain.sys.development.billdesign.contract.BillProjection;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.HomeDesignVO;
import sm.domain.sys.development.report.model.vo.ReportCatalogVO;
import sm.domain.sys.development.report.model.vo.ReportDesignVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class ReportDesignService {
    private final ReportStore store;
    private final ReportWriter writer;
    private final BillObjectCatalogService bills;
    private final ReportDesignTxService tx;
    private final BillProjection projection;
    private final ConversionStatistics conversions;

    public ReportCatalogVO reportCatalog(ReportForms.Application form) {
        String app = form.application();
        writer.appId(app, false);
        var sources = java.util.stream.Stream.concat(bills.publishedBills(app).stream(), bills.codeDefinitions(app).stream())
                .filter(projection::supports).map(descriptor -> ReportChecks.source(descriptor, conversions.bindings(descriptor.objectKey()))).toList();
        var reports = store.applicationReports(app, false).values().stream().map(item -> {
            var model = item.definition();
            return new ReportCatalogVO.Report(model.reportKey(), model.name(), item.version(), model.fieldId() != null);
        }).sorted(Comparator.comparing(ReportCatalogVO.Report::reportKey)).toList();
        return new ReportCatalogVO(sources, reports);
    }

    public ReportDesignVO report(ReportForms.Open form) {
        writer.appId(form.application(), false);
        return store.open(form.application(), form.id()).view();
    }

    @BizLog(value = "保存统计报表", recordRequest = false, recordResponse = false)
    public ReportDesignVO saveReport(ReportForms.Save form) {
        return tx.save(form);
    }

    @BizLog(value = "发布统计报表", recordRequest = false, recordResponse = false)
    public ReportDesignVO publishReport(ReportForms.Publish form) {
        return tx.publish(form);
    }

    public HomeDesignVO homeLayout(ReportForms.Application form) {
        writer.appId(form.application(), false);
        return store.home(form.application()).view();
    }

    @BizLog(value = "保存首页编排", recordRequest = false, recordResponse = false)
    public HomeDesignVO saveHomeLayout(ReportForms.SaveHome form) {
        return tx.saveHome(form);
    }

    @BizLog(value = "发布首页编排", recordRequest = false, recordResponse = false)
    public HomeDesignVO publishHomeLayout(ReportForms.PublishHome form) {
        return tx.publishHome(form);
    }
}
