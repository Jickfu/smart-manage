package sm.domain.sys.monitor.slowsql.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.alibaba.druid.filter.stat.StatFilter;
import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.stat.JdbcDataSourceStat;
import com.alibaba.druid.stat.JdbcSqlStat;
import org.junit.jupiter.api.Test;

import sm.domain.sys.monitor.slowsql.model.vo.SlowSqlSnapshotVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlowSqlStatAccessorTests {
    @Test
    void snapshotOnlyReturnsSqlWhoseMaximumDurationReachesThreshold() {
        DruidDataSource dataSource = mock(DruidDataSource.class);
        StatFilter filter = new StatFilter();
        filter.setSlowSqlMillis(1000);
        when(dataSource.getProxyFilters()).thenReturn(List.of(filter));
        JdbcSqlStat slow = new JdbcSqlStat("select * from slow_table where id = ?");
        slow.addExecuteTime(1_500_000_000L);
        JdbcSqlStat fast = new JdbcSqlStat("select 1");
        fast.addExecuteTime(10_000_000L);
        when(dataSource.getSqlStatMap()).thenReturn(new ConcurrentHashMap<>(Map.of(
                slow.getSql(), slow,
                fast.getSql(), fast)));

        SlowSqlSnapshotVO result = new SlowSqlStatAccessor(dataSource).snapshot("instance1");

        assertEquals(1, result.getRecords().size());
        assertEquals("select * from slow_table where id = ?", result.getRecords().getFirst().getSql());
        assertEquals(1000, result.getThresholdMs());
    }

    @Test
    void clearDoesNotResetPoolStatistics() {
        DruidDataSource dataSource = mock(DruidDataSource.class);
        StatFilter filter = new StatFilter();
        when(dataSource.getProxyFilters()).thenReturn(List.of(filter));
        filter.setSlowSqlMillis(1000);
        // 使用真实统计容器，确保每次读取都得到新的浅拷贝。
        JdbcDataSourceStat statistics = new JdbcDataSourceStat("test", "jdbc:postgresql://localhost/test");
        JdbcSqlStat slow = statistics.createSqlStat("select 1");
        slow.incrementExecuteSuccessCount();
        slow.addExecuteTime(1_500_000_000L);
        when(dataSource.getSqlStatMap()).thenAnswer(invocation -> statistics.getSqlStatMap());
        SlowSqlStatAccessor accessor = new SlowSqlStatAccessor(dataSource);
        assertEquals(1, accessor.snapshot("instance1").getRecords().size());

        SlowSqlSnapshotVO result = accessor.clear("instance1");

        assertTrue(result.getRecords().isEmpty());
        assertTrue(accessor.snapshot("instance1").getRecords().isEmpty());
        assertEquals(0, slow.getExecuteCount());
        slow.incrementExecuteSuccessCount();
        slow.addExecuteTime(1_200_000_000L);
        var after = accessor.snapshot("instance1").getRecords().getFirst();
        assertEquals(1, after.getExecuteCount());
        assertEquals(1200, after.getExecuteMillisMax());
        verify(dataSource, never()).resetStat();
    }
}
