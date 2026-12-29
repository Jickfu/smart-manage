package sm.domain.sys.development.appsolution.model.form;

import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "发布应用方案")
public record SolutionPublishForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "草稿并发版本") Integer version,
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release,
        @Schema(description = "版本说明") String description,
        @Schema(description = "已确认的单据对象键、转换规则编码对应的来源发布版本") Map<String, Integer> versions) {
}
