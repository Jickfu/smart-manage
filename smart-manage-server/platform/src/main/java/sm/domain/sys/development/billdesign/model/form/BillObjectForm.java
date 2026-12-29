package sm.domain.sys.development.billdesign.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "业务对象结构查询")
public record BillObjectForm(
        @Schema(description = "对象业务键") @NotBlank @Size(max = 120) String objectKey) {
}
