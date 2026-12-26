package sm.domain.sys.base.user.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;

@Schema(description = "用户导入结果输出模型")
public record UserImportResultVO(
        @Schema(description = "仍在处理时为真，只报告已经提交的批次") boolean pending,
        @Schema(description = "已提交批次的原始 Excel 行号范围，按提交顺序排列") List<String> committedRows,
        @Schema(description = "本次导入的数据行总数") int total,
        @Schema(description = "成功导入数量") int success,
        @Schema(description = "导入失败数量") int failed,
        @Schema(description = "导入错误说明列表") List<String> errors,
        @Schema(description = "导入警告说明列表") List<String> warnings,
        @Schema(description = "导入生成的凭据文件下载信息") List<FileArtifactReference> credentialFiles,
        @Schema(description = "导入错误文件下载信息") FileArtifactReference errorFile) {
}
