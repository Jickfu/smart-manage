package sm.domain.sys.base.fileconfig.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "本地存储目录检查表单")
public class LocalTestForm {
    @NotBlank(message = "本地目录不能为空")
    @Size(max = 500)
    @Schema(description = "服务端本地存储目录")
    private String localDir;
}
