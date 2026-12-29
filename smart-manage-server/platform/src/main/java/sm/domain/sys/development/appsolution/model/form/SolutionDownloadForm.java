package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "下载应用方案")
public record SolutionDownloadForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release) {
}
