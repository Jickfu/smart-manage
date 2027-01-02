package sm.domain.sys.development.report.service;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery.Published;
import sm.domain.sys.development.report.model.form.ReportDetailsForm;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.ReportQueryVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.report.service.ReportChecks.application;
import static sm.domain.sys.development.report.service.ReportChecks.check;
import static sm.domain.sys.development.report.service.ReportChecks.current;
import static sm.domain.sys.development.report.service.ReportChecks.spec;

/** 查询持有报表及源单发布版本的共享锁。设计权限不授予任何单据数据访问权。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class ReportQueryTxService {
    private final ReportStore store;
    private final BillStatistics statistics;
    private final ReportLines lines;
    private final CurrentUserContext user;
    private final UserAuthorizationAccessor authorization;

    private Set<String> grants() {
        return user.isAdministrator() ? Set.of() : Set.copyOf(authorization.permissionNumbers(user.getUserId(), user.getOrgId()));
    }

    private boolean allowed(String key, Set<String> grants) {
        return ReportChecks.allowed(key, user.isAdministrator(), grants);
    }

    private Published<ReportDefinition> report(String key) {
        String app = application(key);
        if (!allowed(key, grants())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "没有报表查询权限");
        }
        return store.runtime(app, Set.of(key)).stream().findFirst().orElseThrow(() -> new BizException(ResultEnum.NOT_FOUND, "报表尚未发布或应用不可用"));
    }

    private BillStatistics.Filter filter(LocalDate start, LocalDate end, String status) {
        check(start.getYear() > 0 && end.getYear() <= 9999 && !end.isBefore(start) && end.isBefore(start.plusYears(10)), "请指定不超过十年的有效业务日期范围");
        return new BillStatistics.Filter(start, end, status);
    }

    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ, timeout = 15)
    public ReportQueryVO query(ReportForms.Query form) {
        var published = report(form.reportKey());
        var definition = published.definition();
        LocalDate start = form.startDate();
        LocalDate end = form.endDate();
        if (start == null) {
            boolean year = "YEAR".equals(definition.period());
            var today = LocalDate.now();
            start = year ? today.withDayOfYear(1) : today.withDayOfMonth(1);
            end = (year ? start.plusYears(1) : start.plusMonths(1)).minusDays(1);
        }
        if (definition.lines() != null) {
            return lines.execute(definition, published.version(), filter(start, end, form.status()), form);
        }
        check(form.keyword() == null && form.progress() == null && form.terms() == null, "单头统计不支持明细筛选");
        var summary = statistics.query(spec(definition), filter(start, end, form.status()));
        return new ReportQueryVO(definition, published.version(), start, end, summary);
    }

    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ, timeout = 15)
    public ReportQueryVO output(ReportForms.Query form, int version, String action) {
        check(("print".equals(action) || "export".equals(action)) && form != null && form.reportKey() != null && form.startDate() != null && form.endDate() != null, "请先查询报表");
        if (!user.isAdministrator() && !grants().contains(form.reportKey().replace('.', ':') + ":" + action)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "没有相应的报表输出权限");
        }
        var result = query(form);
        current(result.version() == version);
        return result;
    }

    public BillStatistics.Page details(ReportDetailsForm form) {
        var published = report(form.getReportKey());
        current(published.version() == form.getVersion());
        check(published.definition().lines() == null, "明细报表请按当前授权查询行");
        return statistics.details(spec(published.definition()), filter(form.getStartDate(), form.getEndDate(), form.getStatus()), form.getGroupKey(), form.getPageNum(), form.getPageSize());
    }

    public HomeLayout home(String application) {
        var home = store.publishedHome(application);
        if (home.cards().isEmpty()) {
            return home;
        }
        var keys = home.cards().stream().map(HomeLayout.Card::reportKey).collect(Collectors.toSet());
        var grants = grants();
        var visible = new HashSet<String>();
        for (var item : store.runtime(application, keys)) {
            var definition = item.definition();
            String key = definition.reportKey();
            if (!keys.contains(key) || !allowed(key, grants)) {
                continue;
            }
            try {
                if (definition.lines() == null) {
                    statistics.authorize(spec(definition));
                } else {
                    lines.authorize(definition);
                }
                visible.add(key);
            } catch (BizException failure) {
                // 撤权或依赖已失效时连卡片标题也不下发，数据库等非业务异常仍交给统一异常处理。
                if (!Set.of(ResultEnum.PERMISSION_ERROR.getCode(), ResultEnum.NOT_FOUND.getCode(), ResultEnum.DATA_CONFLICT.getCode()).contains(failure.getCode())) {
                    throw failure;
                }
            }
        }
        return new HomeLayout(home.cards().stream().filter(card -> visible.contains(card.reportKey())).toList());
    }
}
