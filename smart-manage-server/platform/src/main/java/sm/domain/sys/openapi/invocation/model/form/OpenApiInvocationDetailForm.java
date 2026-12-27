package sm.domain.sys.openapi.invocation.model.form;

import java.time.LocalDateTime;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放接口调用日志详情输入表单")
public record OpenApiInvocationDetailForm(
        @NotNull @Schema(description = "ID") Long id,
        @NotNull @Schema(description = "请求时间，按秒与日志 ID 共同定位月度分区记录") LocalDateTime requestTime) {
}
