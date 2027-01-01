package sm.domain.sys.development.report.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.model.form.ReportDetailsForm;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.ReportQueryVO;
import sm.domain.sys.development.report.service.ReportQueryService;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class ReportQueryController {
    private final ReportQueryService service;

    @PostMapping("/sys/development/report/query")
    @SaCheckLogin
    public Result<ReportQueryVO> query(@RequestBody ReportForms.Query request) {
        return Result.success(service.query(request));
    }

    @PostMapping("/sys/development/report/details")
    @SaCheckLogin
    public Result<PageData<BillStatistics.Row>> details(@RequestBody ReportDetailsForm request) {
        return Result.success(service.details(request));
    }

    @PostMapping("/sys/development/report/home")
    @SaCheckLogin
    public Result<HomeLayout> home(@RequestBody ReportForms.Application request) {
        return Result.success(service.home(request));
    }
}
