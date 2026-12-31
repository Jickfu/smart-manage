package sm.domain.sys.development.billdesign.contract;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "整单附件面板与提交约束，文件类型、大小及临时有效期由平台统一维护")
public record BillAttachmentSpec(
        @Schema(description = "面板标题") String title,
        @Schema(description = "初始折叠") boolean collapsed,
        @Schema(description = "提交必传") boolean requiredOnSubmit,
        @Schema(description = "最多选择件数，未配置时不限制件数") Integer maxCount,
        @Schema(description = "显示上传人") boolean showUploader,
        @Schema(description = "显示上传时间") boolean showTime,
        @Schema(description = "允许填写附件备注") boolean allowRemark) {
}
