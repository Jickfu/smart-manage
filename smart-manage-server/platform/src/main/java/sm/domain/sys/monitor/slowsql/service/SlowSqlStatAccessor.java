package sm.domain.sys.monitor.slowsql.service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

import com.alibaba.druid.filter.Filter;
import com.alibaba.druid.filter.stat.StatFilter;
import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.stat.JdbcSqlStat;
import org.springframework.stereotype.Component;

import sm.domain.sys.monitor.slowsql.model.vo.SlowSqlSnapshotVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 读取和控制当前主数据源的 Druid SQL 内存统计。 */
@Component
class SlowSqlStatAccessor {
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final DruidDataSource dataSource;

    SlowSqlStatAccessor(DruidDataSource dataSource) {
        this.dataSource = dataSource;
    }

    SlowSqlSnapshotVO snapshot(String instanceId) {
        StatFilter statFilter = requireStatFilter();
        long thresholdMs = statFilter.getSlowSqlMillis();
        // 先跳过未达阈值的统计，复制后复核是否已被并发清空，排序只使用快照值。
        List<SlowSqlSnapshotVO.SqlStatVO> records = dataSource.getSqlStatMap().values().stream()
                .filter(stat -> stat.getExecuteMillisMax() >= thresholdMs)
                .map(this::toVO)
                .filter(stat -> stat.getExecuteMillisMax() >= thresholdMs)
                .sorted(Comparator.comparingLong(SlowSqlSnapshotVO.SqlStatVO::getExecuteMillisMax).reversed())
                .toList();
        SlowSqlSnapshotVO result = new SlowSqlSnapshotVO();
        result.setInstanceId(instanceId);
        result.setSampleTime(TIME_FORMATTER.format(LocalDateTime.now()));
        result.setThresholdMs(thresholdMs);
        result.setRecords(records);
        return result;
    }

    SlowSqlSnapshotVO updateThreshold(String instanceId, long thresholdMs) {
        requireStatFilter().setSlowSqlMillis(thresholdMs);
        return snapshot(instanceId);
    }

    SlowSqlSnapshotVO clear(String instanceId) {
        // Druid 返回的 Map 是浅拷贝。重置其指向的真实 SQL 统计，保留连接池累计指标。
        requireStatFilter();
        dataSource.getSqlStatMap().values().forEach(JdbcSqlStat::reset);
        return snapshot(instanceId);
    }

    private StatFilter requireStatFilter() {
        for (Filter filter : dataSource.getProxyFilters()) {
            if (filter instanceof StatFilter statFilter) {
                return statFilter;
            }
        }
        throw new BizException(ResultEnum.CONFIG_ERROR, "主数据源未启用 Druid StatFilter");
    }

    private SlowSqlSnapshotVO.SqlStatVO toVO(JdbcSqlStat stat) {
        SlowSqlSnapshotVO.SqlStatVO result = new SlowSqlSnapshotVO.SqlStatVO();
        result.setId(stat.getId());
        result.setSql(stat.getSql());
        result.setExecuteCount(stat.getExecuteCount());
        result.setExecuteSuccessCount(stat.getExecuteSuccessCount());
        result.setErrorCount(stat.getErrorCount());
        result.setExecuteMillisTotal(stat.getExecuteMillisTotal());
        result.setExecuteMillisMax(stat.getExecuteMillisMax());
        result.setExecuteMillisAverage(result.getExecuteCount() == 0
                ? 0D
                : (double) result.getExecuteMillisTotal() / result.getExecuteCount());
        result.setConcurrentMax(stat.getConcurrentMax());
        result.setInTransactionCount(stat.getInTransactionCount());
        result.setUpdateCount(stat.getUpdateCount());
        result.setFetchRowCount(stat.getFetchRowCount());
        result.setLastExecuteTime(formatTime(stat.getExecuteLastStartTime()));
        return result;
    }

    private String formatTime(Date time) {
        return time == null ? null : TIME_FORMATTER.format(time.toInstant().atZone(ZoneId.systemDefault()));
    }
}
