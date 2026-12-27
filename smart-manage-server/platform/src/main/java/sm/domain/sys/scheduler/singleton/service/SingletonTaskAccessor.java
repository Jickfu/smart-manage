package sm.domain.sys.scheduler.singleton.service;

import java.sql.Connection;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.scheduler.singleton.contract.SingletonTaskDefinition;
import sm.domain.sys.scheduler.singleton.model.entity.SingletonTaskEntity;
import sm.domain.sys.scheduler.singleton.model.form.SingletonListForm;
import sm.domain.sys.scheduler.singleton.model.vo.SingletonEventVO;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;

/** 共享状态访问；执行者的状态写入使用实际持锁会话，管理命令使用普通事务连接。 */
@Component
public class SingletonTaskAccessor {
    private static final String OBSERVED_COLUMNS = """
        id,number,name,app_number,description,controllable,requested,version,owner_instance_id,run_id,
        generation,started_at,heartbeat_at,retry_at,last_error,
        CASE WHEN owner_instance_id IS NOT NULL AND (heartbeat_at IS NULL OR heartbeat_at < localtimestamp - interval '15 seconds')
             THEN 'UNKNOWN' ELSE state END AS state
        """;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    public SingletonTaskAccessor(DataSource dataSource) {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(3);
        namedJdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    static JdbcTemplate session(Connection connection) {
        JdbcTemplate template = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        template.setQueryTimeout(3);
        return template;
    }

    public void register(SingletonTaskDefinition definition) {
        jdbc.update("""
            INSERT INTO t_sys_singleton_task(id,number,name,app_number,description,controllable,requested)
            VALUES (?,?,?,?,?,?,?) ON CONFLICT (number) DO NOTHING
            """, com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(), definition.number(), definition.name(), definition.appNumber(), definition.description(),
                definition.controllable(), definition.autoStart());
        // 同一编码的发布元数据不可由不同版本节点来回覆盖；变更须随迁移显式交付。
        SingletonTaskEntity stored = find(definition.number());
        if (!stored.getName().equals(definition.name()) || !stored.getAppNumber().equals(definition.appNumber())
                || !stored.getDescription().equals(definition.description())
                || stored.getControllable() != definition.controllable()) {
            throw new IllegalStateException("单例任务元数据与持久定义不一致，请检查发布迁移");
        }
    }

    public SingletonTaskEntity find(String number) {
        return find(jdbc, number);
    }

    static SingletonTaskEntity find(JdbcTemplate source, String number) {
        List<SingletonTaskEntity> rows = source.query("SELECT " + OBSERVED_COLUMNS + " FROM t_sys_singleton_task WHERE number=?",
                BeanPropertyRowMapper.newInstance(SingletonTaskEntity.class), number);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    PageData<SingletonTaskEntity> listPage(SingletonListForm form, ListSqlQuery filters) {
        // 先按心跳计算实际状态，再筛选和分页，避免失联任务被当作运行中。
        var source = new StringBuilder(" FROM (SELECT ").append(OBSERVED_COLUMNS)
                .append(" FROM t_sys_singleton_task) observed WHERE (strpos(number,:keyword)>0 OR strpos(name,:keyword)>0)");
        var params = new MapSqlParameterSource("keyword", form.getKeyword() == null ? "" : form.getKeyword().trim());
        // Service 仅注册 IN 类型的状态列，列名来自固定白名单，条件值全部绑定。
        int index = 0;
        for (var condition : filters.conditions()) {
            String key = "filter" + index++;
            source.append(" AND ").append(condition.column()).append(" IN (:").append(key).append(")");
            params.addValue(key, condition.values());
        }
        long total = namedJdbc.queryForObject("SELECT count(*)" + source, params, Long.class);
        long offset = (form.getPageNum() - 1L) * form.getPageSize();
        params.addValue("limit", form.getPageSize()).addValue("offset", offset);
        List<SingletonTaskEntity> records = namedJdbc.query("SELECT *" + source + " ORDER BY number LIMIT :limit OFFSET :offset",
                params, BeanPropertyRowMapper.newInstance(SingletonTaskEntity.class));
        return PageData.of(total, form.getPageNum(), form.getPageSize(), records);
    }

    public int control(String number, int version, boolean requested) {
        // 仅期望状态真实切换时递增版本并记录事件，重发同一状态不能产生虚假的启停记录。
        int changed = jdbc.update("""
            UPDATE t_sys_singleton_task SET requested=?,version=version+1
            WHERE number=? AND version=? AND controllable AND requested <> ?
              AND (NOT ? OR (owner_instance_id IS NULL AND state IN ('STOPPED','FAILED')))
            """, requested, number, version, requested, requested);
        if (changed == 1) {
            event(jdbc, number, requested ? "START_REQUESTED" : "STOP_REQUESTED", null, null, null);
        }
        return changed;
    }

    public List<SingletonEventVO> events(String number) {
        return jdbc.query("""
            SELECT id,occurred_at,event_type,instance_id,run_id,reason FROM t_sys_singleton_event
            WHERE task_number=? ORDER BY id DESC LIMIT 200
            """, (row, rowNumber) -> new SingletonEventVO(row.getLong(1), row.getTimestamp(2).toLocalDateTime(),
                row.getString(3), row.getString(4), row.getString(5), row.getString(6)), number);
    }

    static void event(JdbcTemplate source, String number, String type, String instance, String runId, String reason) {
        // 前序状态更新可能等待行锁，事件时间取写入语句的开始时刻，避免沿用等待前的事务时间。
        source.update("""
                INSERT INTO t_sys_singleton_event(task_number,event_type,instance_id,run_id,reason,occurred_at)
                VALUES (?,?,?,?,?,statement_timestamp()::timestamp)
                """,
                number, type, instance, runId, reason);
        source.update("""
            DELETE FROM t_sys_singleton_event WHERE task_number=? AND id NOT IN
            (SELECT id FROM t_sys_singleton_event WHERE task_number=? ORDER BY id DESC LIMIT 200)
            """, number, number);
    }

    public void guard(String number, String runId, long generation) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(java.util.Objects.requireNonNull(jdbc.getDataSource()))) {
            throw new IllegalStateException("运行代际校验必须位于业务写入事务内");
        }
        // 先锁住运行行，再按锁等待结束时的数据库时钟检查心跳，不能沿用业务事务开始时的时间。
        var rows = jdbc.queryForList("""
            WITH active_run AS MATERIALIZED (
                SELECT heartbeat_at FROM t_sys_singleton_task
                WHERE number=? AND run_id=? AND generation=? AND requested AND state IN ('STARTING','RUNNING')
                FOR UPDATE
            )
            SELECT 1 FROM active_run WHERE heartbeat_at >= clock_timestamp()::timestamp - interval '15 seconds'
            """, number, runId, generation);
        if (rows.isEmpty()) {
            throw new IllegalStateException("单例任务执行权已经失效");
        }
    }
}
