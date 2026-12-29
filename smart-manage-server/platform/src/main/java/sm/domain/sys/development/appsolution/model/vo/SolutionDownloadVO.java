package sm.domain.sys.development.appsolution.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用方案制品")
public record SolutionDownloadVO(
        @Schema(description = "方案编码和版本组成的文件名") String filename,
        @Schema(description = "不可变方案 ZIP 的原始字节") byte[] content) {
}
