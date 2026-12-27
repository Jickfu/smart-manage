package sm.domain.sys.openapi.home.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.openapi.home.mapper.OpenApiHomeMapper;
import sm.domain.sys.openapi.home.model.vo.OpenApiApplicationCountVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiCallRankingVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiCatalogCountVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiHourlyCallsVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiInvocationOverviewVO;
import sm.system.time.BusinessTime;

@Service
@RequiredArgsConstructor
public class OpenApiHomeService {
    private final OpenApiHomeMapper mapper;

    public OpenApiApplicationCountVO applications() {
        return new OpenApiApplicationCountVO(mapper.countEnabledApplications());
    }

    public OpenApiCatalogCountVO catalog() {
        return new OpenApiCatalogCountVO(mapper.countPublishedVersions());
    }

    public OpenApiInvocationOverviewVO invocations() {
        return invocations(Clock.systemUTC());
    }

    OpenApiInvocationOverviewVO invocations(Clock clock) {
        // PostgreSQL 的时间戳精度为微秒，分桶原点与数据库入参对齐。
        var end = LocalDateTime.now(clock.withZone(BusinessTime.ZONE)).truncatedTo(ChronoUnit.MICROS);
        var begin = end.minusHours(24);
        var hours = new ArrayList<OpenApiHourlyCallsVO>(24);
        for (int index = 0; index < 24; index++) {
            hours.add(new OpenApiHourlyCallsVO(begin.plusHours(index), 0, 0));
        }
        var operations = new ArrayList<OpenApiCallRankingVO>();
        var applications = new ArrayList<OpenApiCallRankingVO>();
        long todayTotal = 0;
        long todaySuccess = 0;
        boolean hasFailures = false;
        for (var counts : mapper.counts(begin, end, end.toLocalDate().atStartOfDay())) {
            if (counts.startTime() != null) {
                int index = Math.toIntExact(ChronoUnit.HOURS.between(begin, counts.startTime()));
                hours.set(index, new OpenApiHourlyCallsVO(counts.startTime(), counts.total(), counts.failed()));
                todayTotal += counts.todayTotal();
                todaySuccess += counts.todaySuccess();
                hasFailures |= counts.failed() > 0;
            } else if (counts.operationKey() != null) {
                operations.add(new OpenApiCallRankingVO(counts.operationKey(), counts.total()));
            } else if (counts.applicationNumber() != null) {
                applications.add(new OpenApiCallRankingVO(counts.applicationNumber(), counts.total()));
            }
        }
        // 全部成功时无需为了查找五条失败记录再次遍历整个时间窗口。
        return new OpenApiInvocationOverviewVO(todayTotal, todaySuccess, hours, operations, applications,
                hasFailures ? mapper.recentFailures(begin, end) : List.of());
    }
}
