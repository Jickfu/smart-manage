package sm.system.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "主键 id")
public class IdForm {
    @Schema(description = "ID")
    @NotNull(message = "id 不能为空")
    private Long id;
}
