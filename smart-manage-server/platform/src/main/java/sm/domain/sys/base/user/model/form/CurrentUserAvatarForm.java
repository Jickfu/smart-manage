package sm.domain.sys.base.user.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "当前用户头像替换或清除命令")
public record CurrentUserAvatarForm(
        @Schema(description = "用户看到的原头像附件 ID，原来没有头像时为空") Long expectedAvatarAttachmentId,
        @Schema(description = "新头像附件 ID，清除头像时为空") Long avatarAttachmentId,
        @Schema(description = "新头像附件的上传会话，替换时必填") String uploadSessionId) {
}
