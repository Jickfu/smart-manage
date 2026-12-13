package sm.domain.sys.base.user.model.form;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.domain.sys.base.user.model.Gender;

/**
 * 当前用户可自行维护的基础资料。
 */
@Schema(description = "当前用户个人资料输入表单")
@Data
public class CurrentUserProfileForm {
    @Schema(description = "名称")
    @NotBlank(message = "姓名不能为空")
    @Size(max = 255, message = "姓名不能超过255个字符")
    private String name;
    @Schema(description = "性别")
    private Gender gender;
    @Schema(description = "生日")
    private LocalDate birthday;
}
