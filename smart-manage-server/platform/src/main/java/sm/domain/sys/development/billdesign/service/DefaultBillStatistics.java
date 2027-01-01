package sm.domain.sys.development.billdesign.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.ArgumentPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.requireContext;
import static sm.system.bill.StandardBillStatus.AUDITED;
import static sm.system.bill.StandardBillStatus.SAVED;
import static sm.system.bill.StandardBillStatus.SUBMITTED;

/** 分组和穿透使用同一份可见单头查询。调用方只提供稳定字段标识，物理表、列与统计表达式均由本模块解析。 */
@Component
@RequiredArgsConstructor
class DefaultBillStatistics implements BillStatistics {
    private static final int GROUP_LIMIT = 120;
    private static final int TIMEOUT_SECONDS = 10;
    private final BillRuntimeReader reader;
    private final UserDataScopeReader scopes;
    private final JdbcTemplate jdbc;

    @Override
    public void authorize(Spec spec) {
        authorized(spec, new ArrayList<>());
    }

    @Override
    public Summary query(Spec spec, Filter filter) {
        var params = new ArrayList<Object>();
        var plan = authorized(spec, params);
        String source = source(plan, filter, null, params);
        // 单据状态和业务日期均非空，只有 ROLLUP 的总计行分组键为空。多读一组检测超限，不能返回残缺合计。
        String sql = """
                WITH visible AS (%s)
                SELECT group_key, count(*) AS item_count, sum(metric) AS amount
                FROM visible GROUP BY ROLLUP(group_key) ORDER BY group_key NULLS LAST LIMIT ?
                """.formatted(source);
        params.add(GROUP_LIMIT + 2);
        return execute(sql, params, result -> {
            var groups = new ArrayList<Group>();
            while (result.next()) {
                String key = result.getString("group_key");
                long count = result.getLong("item_count");
                String total = amount(result);
                if (key == null) {
                    return new Summary(count, total, groups, plan.workflow());
                }
                check(groups.size() < GROUP_LIMIT, "统计分组过多，请缩小日期范围");
                groups.add(new Group(key, count, total));
            }
            throw new IllegalStateException("报表缺少单头合计");
        });
    }

    @Override
    public Page details(Spec spec, Filter filter, String groupKey, int pageNum, int pageSize) {
        check(groupKey != null && !groupKey.isBlank(), "请指定统计分组");
        check(pageNum > 0 && pageSize > 0 && pageSize <= 100, "报表明细页码或每页条数无效");
        var params = new ArrayList<Object>();
        String source = source(authorized(spec, params), filter, groupKey, params);
        // 同一条语句获取数量和明细，避免并发变更造成总数与分页不一致。页码超出末页也保留真实总数。
        String sql = """
                WITH visible AS (%s),
                     items AS (SELECT * FROM visible ORDER BY biz_date DESC,id DESC LIMIT ? OFFSET ?)
                SELECT totals.item_count, items.id, items.number, items.biz_date, items.bill_status, items.metric AS amount
                FROM (SELECT count(*) AS item_count FROM visible) totals LEFT JOIN items ON true
                ORDER BY items.biz_date DESC,items.id DESC
                """.formatted(source);
        params.add(pageSize);
        params.add((pageNum - 1L) * pageSize);
        return execute(sql, params, result -> {
            var rows = new ArrayList<Row>();
            long total = 0;
            while (result.next()) {
                total = result.getLong("item_count");
                Long id = result.getObject("id", Long.class);
                if (id != null) {
                    rows.add(new Row(id, result.getString("number"), result.getObject("biz_date", LocalDate.class), result.getString("bill_status"), amount(result)));
                }
            }
            return new Page(total, rows);
        });
    }

    private record Plan(String sql, String grouping, boolean monthly, boolean workflow, Set<String> statuses) {
    }

    private Plan authorized(Spec spec, List<Object> params) {
        check(spec != null, "请指定统计指标");
        requireContext(spec.objectKey(), spec.version());
        // 设计单据运行入口排除代码对象并锁定当前发布版本；报表读取不要求编辑或转换权限。
        var access = reader.request(spec.objectKey(), spec.version(), "listPage");
        var model = access.model();
        check(!model.hasMasterData(), "报表仅支持设计单据");
        String metric = metric(access, spec);
        var allowed = model.workflowEnabled() ? Set.of(SAVED.getValue(), SUBMITTED.getValue(), AUDITED.getValue()) : Set.of(SAVED.getValue(), SUBMITTED.getValue());
        check(allowed.containsAll(spec.statuses()) && new HashSet<>(spec.statuses()).size() == spec.statuses().size(), "报表单据状态无效");
        boolean monthly = "MONTH".equals(spec.grouping());
        check(monthly || "STATUS".equals(spec.grouping()), "请选择按状态或业务月份分组");
        String grouping = monthly ? "to_char(head.biz_date, 'YYYY-MM')" : "head.bill_status";
        var head = model.entities().getFirst();
        // 展开分录的列表可能为一个单头返回多个 ID。半连接只保留满足固定条件的单头，金额相同的不同单据仍分别计入。
        String ids = new BillListQuery(model, scopes).visibleOwnerIds(head, access.orgId(), access.userId(), params);
        String sql = "SELECT head.id,head.number,head.biz_date,head.bill_status," + metric + " AS metric," + grouping + " AS group_key"
                + " FROM " + BillTableFields.table(model, head) + " head WHERE head.id IN (" + ids + ")";
        if (!spec.statuses().isEmpty()) {
            sql += " AND head.bill_status IN (" + String.join(",", Collections.nCopies(spec.statuses().size(), "?")) + ")";
            params.addAll(spec.statuses());
        }
        return new Plan(sql, grouping, monthly, model.workflowEnabled(), allowed);
    }

    private static String source(Plan plan, Filter filter, String groupKey, List<Object> params) {
        check(filter != null && filter.startDate() != null && filter.endDate() != null && !filter.endDate().isBefore(filter.startDate())
                && filter.startDate().getYear() > 0 && filter.endDate().getYear() <= 9999, "请指定有效的业务日期范围");
        String sql = plan.sql() + " AND head.biz_date BETWEEN ? AND ?";
        params.add(filter.startDate());
        params.add(filter.endDate());
        if (filter.status() != null) {
            check(plan.statuses().contains(filter.status()), "报表单据状态无效");
            sql += " AND head.bill_status = ?";
            params.add(filter.status());
        }
        if (groupKey != null) {
            check(plan.monthly() ? groupKey.matches("[0-9]{4}-(0[1-9]|1[0-2])") : plan.statuses().contains(groupKey), "统计分组无效");
            sql += " AND " + plan.grouping() + " = ?";
            params.add(groupKey);
        }
        return sql;
    }

    private static String metric(Access access, Spec spec) {
        if (spec.fieldId() == null) {
            check(spec.fieldType() == null && spec.scale() == null, "计数指标不能指定字段类型或小数位");
            return "NULL::numeric";
        }
        var field = access.model().entities().getFirst().fields().stream().filter(item -> item.id().equals(spec.fieldId())).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "合计字段不是当前单头字段"));
        access.fields().requireRead(field.id());
        check(field.type().equals(spec.fieldType()) && switch (field.type()) {
            case "INTEGER" -> spec.scale() == null || spec.scale() == 0;
            case "DECIMAL" -> Objects.requireNonNullElse(field.scale(), 2).equals(spec.scale());
            default -> false;
        }, "请核对单头合计字段的数值类型和小数位");
        return "head." + BillTableFields.column(field);
    }

    private static String amount(ResultSet result) throws SQLException {
        var value = result.getBigDecimal("amount");
        return value == null ? null : value.toPlainString();
    }

    private <Result> Result execute(String sql, List<Object> params, ResultSetExtractor<Result> extractor) {
        try {
            return jdbc.query(sql, statement -> {
                // 只设置本次查询的时限，不能改动共享模板或延长外层事务的剩余时限。
                int timeout = statement.getQueryTimeout();
                if (timeout == 0 || timeout > TIMEOUT_SECONDS) {
                    statement.setQueryTimeout(TIMEOUT_SECONDS);
                }
                new ArgumentPreparedStatementSetter(params.toArray()).setValues(statement);
            }, extractor);
        } catch (DataAccessException exception) {
            // PostgreSQL 取消超时语句时使用 57014，统一交给项目的查询超时处理。
            if (exception.getMostSpecificCause() instanceof SQLException error && "57014".equals(error.getSQLState())) {
                throw new QueryTimeoutException("单据统计超时", exception);
            }
            throw exception;
        }
    }
}
