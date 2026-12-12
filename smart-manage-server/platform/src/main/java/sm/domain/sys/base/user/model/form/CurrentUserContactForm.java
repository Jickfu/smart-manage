package sm.domain.sys.base.user.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 当前用户通过二级认证修改手机，邮箱使用单独的验证码绑定入口。
 */
@Schema(description = "当前用户联系方式输入表单")
@Data
public class CurrentUserContactForm {
    @Schema(description = "联系方式修改的身份验证方式，当前仅支持 PASSWORD")
    @NotBlank(message = "验证方式不能为空")
    @Pattern(regexp = "PASSWORD", message = "当前仅支持密码验证")
    private String verificationMethod;

    @Schema(description = "密码，按浏览器密码加密协议提交")
    @NotBlank(message = "密码不能为空")
    private String password;

    @Schema(description = "联系方式类型，仅支持 PHONE")
    @NotBlank(message = "联系方式类型不能为空")
    @Pattern(regexp = "PHONE", message = "此入口仅支持手机号，邮箱请通过验证码绑定")
    private String type;

    @Schema(description = "待设置的新手机号码")
    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String value;
}
