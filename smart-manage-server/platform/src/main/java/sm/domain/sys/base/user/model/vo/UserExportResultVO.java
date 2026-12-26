package sm.domain.sys.base.user.model.vo;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;

@Schema(description = "用户导出制品及回导排除说明")
public record UserExportResultVO(
        @Schema(description = "文件制品引用，沿用原下载字段") @JsonUnwrapped FileArtifactReference artifact,
        @Schema(description = "按导入模板导出时跳过不可回导用户的说明") String warning) {
}
