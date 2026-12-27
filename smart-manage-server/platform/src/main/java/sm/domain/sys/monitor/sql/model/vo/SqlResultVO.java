package sm.domain.sys.monitor.sql.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.system.aop.log.BizLogOutcome;

/**
 * SQL 执行结果
 */
@Data
@Schema(description = "SQL 执行结果")
public class SqlResultVO implements BizLogOutcome {
    @Schema(description = "执行请求标识")
    private String requestId;

    @Schema(description = "实际展示的结果行数")
    private Integer returnedRows;

    @Schema(description = "SQL 执行结果类型：QUERY、DML、DDL、ERROR")
    private String type;

    @Schema(description = "列名列表（包括写入返回的结果集）")
    private List<SqlColumnVO> columns;

    @Schema(description = "数据行（包括写入返回的结果集）")
    private List<List<Object>> rows;

    @Schema(description = "影响/返回行数")
    private Integer rowCount;

    @Schema(description = "执行耗时（ms）")
    private Integer executeDuration;

    @Schema(description = "提示/错误消息")
    private String message;

    @Schema(description = "查询结果是否因行数上限被截断")
    private boolean truncated;

    @Schema(description = "本次执行包含的语句数")
    private Integer statementCount;

    @Schema(description = "批量 INSERT 每条语句的影响行数")
    private List<Integer> statementRowCounts;

    @Override
    public boolean logSuccessful() {
        return "QUERY".equals(type) || "DML".equals(type) || "DDL".equals(type);
    }

    @Override
    public String logReference() {
        return requestId;
    }
}
