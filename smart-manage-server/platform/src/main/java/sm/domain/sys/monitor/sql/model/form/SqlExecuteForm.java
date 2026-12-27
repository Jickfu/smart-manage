package sm.domain.sys.monitor.sql.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * SQL 执行表单
 */
@Data
@Schema(description = "SQL 执行表单")
public class SqlExecuteForm {
    @NotBlank(message = "执行请求标识不能为空")
    @Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", message = "执行请求标识不合法")
    @Schema(description = "执行请求标识")
    private String requestId;

    @NotBlank(message = "SQL 不能为空")
    @Size(max = 100000, message = "SQL 长度不能超过 100000 个字符")
    @Schema(description = "要执行的 SQL 语句")
    private String sql;
}
