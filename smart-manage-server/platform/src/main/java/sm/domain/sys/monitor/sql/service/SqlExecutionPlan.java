package sm.domain.sys.monitor.sql.service;

import java.util.List;

import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.delete.Delete;
import net.sf.jsqlparser.statement.insert.Insert;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.update.Update;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 解析并固定 SQL 控制台允许的执行边界。 */
record SqlExecutionPlan(String type, List<String> statements) {
    private static final int MAX_INSERT_STATEMENTS = 100;

    static SqlExecutionPlan parse(String sql) {
        try {
            List<Statement> parsed = CCJSqlParserUtil.parseStatements(sql).getStatements();
            if (parsed.isEmpty()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "SQL 语句不能为空");
            }
            if (parsed.size() > MAX_INSERT_STATEMENTS) {
                throw new BizException(ResultEnum.PARAM_ERROR, "批量 INSERT 不能超过 100 条");
            }
            if (parsed.size() > 1 && parsed.stream().anyMatch(statement -> !(statement instanceof Insert))) {
                throw new BizException(ResultEnum.PARAM_ERROR, "多语句执行仅允许全部为 INSERT");
            }
            for (Statement statement : parsed) {
                rejectNestedWrites(statement);
            }
            Statement first = parsed.getFirst();
            String type = classify(first);
            List<String> executableStatements = parsed.size() == 1
                    ? List.of(sql)
                    : parsed.stream().map(Statement::toString).toList();
            return new SqlExecutionPlan(type, executableStatements);
        } catch (JSQLParserException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "SQL 语法无法解析：" + exception.getMessage());
        }
    }

    // 内层写操作的行数不会出现在主语句的命令结果中，不能作为可准确审计的写入执行。
    private static void rejectNestedWrites(Statement statement) {
        var items = switch (statement) {
            case Select select -> select.getWithItemsList();
            case Insert insert -> insert.getWithItemsList();
            case Update update -> update.getWithItemsList();
            case Delete delete -> delete.getWithItemsList();
            default -> null;
        };
        if (items != null && items.stream().anyMatch(item -> !(item.getParenthesedStatement() instanceof ParenthesedSelect))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请将写入操作放在主语句中，不能放入 WITH 子句");
        }
    }

    private static String classify(Statement statement) {
        if (statement instanceof Select select) {
            if (select instanceof PlainSelect plain && plain.getIntoTables() != null && !plain.getIntoTables().isEmpty()) {
                return "DDL";
            }
            return "QUERY";
        }
        if (statement instanceof Insert || statement instanceof Update || statement instanceof Delete) {
            return "DML";
        }
        String simpleName = statement.getClass().getSimpleName();
        if (List.of("CreateTable", "CreateIndex", "CreateSchema", "CreateView", "Alter", "Drop", "Truncate", "Comment")
                .contains(simpleName)) {
            return "DDL";
        }
        throw new BizException(ResultEnum.PARAM_ERROR, "不支持执行该类型的 SQL 语句：" + simpleName);
    }
}
