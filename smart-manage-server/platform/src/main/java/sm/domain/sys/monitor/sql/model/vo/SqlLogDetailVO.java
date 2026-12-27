package sm.domain.sys.monitor.sql.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * SQL 执行日志详情 VO
 *
 * @author Chekfu
 */
@Data
@Schema(description = "SQL执行日志详情")
public class SqlLogDetailVO {

    @Schema(description = "ID")
    private Long id;

    @Schema(description = "执行请求标识")
    private String requestId;

    @Schema(description = "展示结果是否截断")
    private Boolean truncated;

    @Schema(description = "实际展示的结果行数")
    private Integer returnedRows;

    @Schema(description = "SQL文本")
    private String sqlText;

    @Schema(description = "执行耗时(ms)")
    private Integer executeDuration;

    @Schema(description = "SQL 执行结果类型：QUERY、DML、DDL、ERROR")
    private String resultType;

    @Schema(description = "行数")
    private Integer rowCount;

    @Schema(description = "错误信息")
    private String errorMessage;

    @Schema(description = "执行人")
    private String createName;

    @Schema(description = "执行IP")
    private String createIp;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    @Schema(description = "创建人")
    private Long createUser;

    @Schema(description = "修改人")
    private Long updateUser;
}
