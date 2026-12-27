package sm.domain.sys.openapi.management.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "第三方应用已保存配置的接入检查项")
public record OpenApiCheckItemVO(
        @Schema(description = "检查项目") String label,
        @Schema(description = "当前配置是否满足该项要求") boolean passed,
        @Schema(description = "检查结果及处理提示") String message,
        @Schema(description = "是否有临期或部分失效提醒") boolean warning) {
}
