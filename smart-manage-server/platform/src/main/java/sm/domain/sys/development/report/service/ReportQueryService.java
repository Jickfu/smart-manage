package sm.domain.sys.development.report.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.model.form.ReportDetailsForm;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.ReportQueryVO;
import sm.system.response.PageData;

import static sm.domain.sys.development.report.service.ReportChecks.check;
import static sm.domain.sys.development.report.service.ReportChecks.parts;

@Service
@RequiredArgsConstructor
public class ReportQueryService {
    private final ReportQueryTxService tx;

    public ReportQueryVO query(ReportForms.Query request) {
        check((request.startDate() == null) == (request.endDate() == null), "请同时提供业务日期的起止日期");
        return tx.query(request);
    }

    /** 模板渲染只接受服务端按当前报表版本重新取到的结果，客户端不能提交打印行或计算值。 */
    public ReportQueryVO forPrint(ReportForms.Output request) {
        return tx.output(request.query(), request.version(), "print");
    }

    public ReportQueryVO forExport(ReportForms.Output request) {
        return tx.output(request.query(), request.version(), "export");
    }

    public PageData<BillStatistics.Row> details(ReportDetailsForm request) {
        check(request.getGroupKey() != null && request.getVersion() != null && request.getStartDate() != null && request.getEndDate() != null, "请先查询报表再查看明细");
        check(request.getFilters() == null && request.getSortField() == null && request.getSortOrder() == null, "报表明细按业务日期和单据标识倒序排列，不支持额外筛选");
        var result = tx.details(request);
        return PageData.of(result.total(), request.getPageNum(), request.getPageSize(), result.rows());
    }

    public HomeLayout home(ReportForms.Application request) {
        parts(request.application());
        return tx.home(request.application());
    }
}
