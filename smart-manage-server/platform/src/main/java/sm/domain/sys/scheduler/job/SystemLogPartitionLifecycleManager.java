package sm.domain.sys.scheduler.job;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import sm.system.time.BusinessTime;

/**
 * 系统日志月分区生命周期执行器。
 * 表名只能来自固定白名单和受校验的 YYYYMM 后缀，禁止接受外部任意标识符。
 */
@Component
@Slf4j
public class SystemLogPartitionLifecycleManager {
    private static final Pattern PARTITION_SUFFIX = Pattern.compile("^(?<parent>[a-z0-9_]+)_p(?<month>\\d{6})$");
    private static final String PARTITION_QUERY = """
            SELECT child.relname
            FROM pg_catalog.pg_inherits inheritance
            JOIN pg_catalog.pg_class parent ON parent.oid = inheritance.inhparent
            JOIN pg_catalog.pg_class child ON child.oid = inheritance.inhrelid
            WHERE parent.oid = pg_catalog.to_regclass(?)
              AND child.relnamespace = parent.relnamespace
            ORDER BY child.relname
            """;

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    private final TransactionTemplate transaction;

    @Autowired
    public SystemLogPartitionLifecycleManager(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this(jdbcTemplate, transactionManager, Clock.system(BusinessTime.ZONE));
    }

    SystemLogPartitionLifecycleManager(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** 启动先补齐当前窗口。默认分区的存量冲突交由告警处理，不阻断已有数据的访问。 */
    public List<String> maintain() {
        Integer created = jdbcTemplate.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class);
        List<String> issues = jdbcTemplate.queryForList("""
                SELECT concat_ws(' ', parent_name, month_start, issue) FROM public.sm_partition_issues()
                """, String.class);
        log.info("系统分区维护完成，新增分区数={}", created);
        if (!issues.isEmpty()) {
            log.warn("系统分区待处理异常={}", issues);
        }
        return issues;
    }

    ArchiveResult archive(SystemLogLifecycleSettings settings) {
        List<String> blocked = new ArrayList<>();
        int archived = process(settings, false, blocked);
        return new ArchiveResult(archived, List.copyOf(blocked));
    }

    int purge(SystemLogLifecycleSettings settings) {
        return process(settings, true, List.of());
    }

    private int process(SystemLogLifecycleSettings settings, boolean purge, List<String> blocked) {
        int processed = 0;
        LocalDate today = LocalDate.now(clock);
        for (SystemLogPartitionDefinition definition : SystemLogPartitionDefinition.VALUES) {
            LocalDate cutoff = today.minusDays(settings.retentionDays(definition));
            String parent = purge ? definition.historyTable() : definition.activeTable();
            for (MonthlyPartition partition : monthlyPartitions(parent, definition.activeTable())) {
                if (processed >= settings.maxPartitionsPerRun()) {
                    return processed;
                }
                if (partition.end().isAfter(cutoff)) {
                    break;
                }
                // 每月独立提交并释放 DDL 锁。同一月的卸载和挂接必须同时成功或同时回滚。
                Boolean changed = transaction.execute(status -> {
                    lockAndVerify(parent, partition);
                    if (purge) {
                        jdbcTemplate.execute("DROP TABLE public." + partition.tableName());
                        return true;
                    }
                    if (definition.protectUnsettledExecutions()) {
                        List<String> pending = jdbcTemplate.queryForList(
                                "SELECT concat(id, ' ', status) FROM public." + partition.tableName()
                                        + " WHERE status IN ('RUNNING', 'UNKNOWN') LIMIT 1",
                                String.class);
                        if (!pending.isEmpty()) {
                            blocked.add(partition.tableName() + " 未决执行实例 " + pending.getFirst());
                            return false;
                        }
                    }
                    jdbcTemplate.execute("ALTER TABLE public." + parent + " DETACH PARTITION public." + partition.tableName());
                    jdbcTemplate.execute("ALTER TABLE public." + definition.historyTable()
                            + " ATTACH PARTITION public." + partition.tableName()
                            + " FOR VALUES FROM ('" + partition.start() + "') TO ('" + partition.end() + "')");
                    return true;
                });
                if (Boolean.TRUE.equals(changed)) {
                    processed++;
                }
            }
        }
        return processed;
    }

    private void lockAndVerify(String parent, MonthlyPartition partition) {
        jdbcTemplate.execute("SET LOCAL lock_timeout = '2s'");
        jdbcTemplate.execute("SELECT public.sm_lock_partition_maintenance()");
        // 清单可能已经变化，持锁后必须重验真实父表和时间边界，不能仅凭分区名删除。
        jdbcTemplate.execute("LOCK TABLE ONLY public." + parent + ", ONLY public." + partition.tableName()
                + " IN ACCESS EXCLUSIVE MODE");
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT public.sm_partition_matches(?, ?, ?)",
                Boolean.class, parent, partition.tableName(), partition.start()))) {
            throw new IllegalStateException("分区归属或范围异常，已停止处理 " + partition.tableName());
        }
    }

    record ArchiveResult(int archived, List<String> blocked) {
    }

    private List<MonthlyPartition> monthlyPartitions(String parentTable, String partitionNamePrefix) {
        return jdbcTemplate.queryForList(PARTITION_QUERY, String.class, "public." + parentTable).stream()
                .map(tableName -> parseMonthlyPartition(partitionNamePrefix, tableName))
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparing(MonthlyPartition::month))
                .toList();
    }

    private MonthlyPartition parseMonthlyPartition(String expectedParent, String tableName) {
        Matcher matcher = PARTITION_SUFFIX.matcher(tableName);
        if (!matcher.matches() || !expectedParent.equals(matcher.group("parent"))) {
            return null;
        }
        String monthValue = matcher.group("month");
        YearMonth month = YearMonth.of(
                Integer.parseInt(monthValue.substring(0, 4)), Integer.parseInt(monthValue.substring(4, 6)));
        return new MonthlyPartition(tableName, month);
    }

    record MonthlyPartition(String tableName, YearMonth month) {
        LocalDate start() {
            return month.atDay(1);
        }

        LocalDate end() {
            return month.plusMonths(1).atDay(1);
        }
    }
}
