package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "下载应用方案")
public record SolutionDownloadForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release,
        @Schema(description = "仅下载指定发布版的交接说明，省略时下载原始方案包") Boolean handover) {
    public SolutionDownloadForm(Long id, String release) {
        this(id, release, null);
    }
}
