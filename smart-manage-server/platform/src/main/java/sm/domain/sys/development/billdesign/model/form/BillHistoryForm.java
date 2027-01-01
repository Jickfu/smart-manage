package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "采用历史设计显示项，不接收定义或属性值")
public record BillHistoryForm(
        @Schema(description = "对象业务键") @NotBlank String objectKey,
        @Schema(description = "当前草稿修订号") @NotNull @PositiveOrZero Integer version,
        @Schema(description = "作为三方比较基线的生效版本") @NotNull @Positive Integer publishedVersion,
        @Schema(description = "拟采用的历史发布版本") @NotNull @Positive Integer sourceVersion,
        @Schema(description = "从历史预览中选取的显示属性路径") @NotEmpty List<@NotBlank String> paths) {

    @Schema(description = "查看不可变设计快照")
    public record Preview(
            @Schema(description = "对象业务键") @NotBlank String objectKey,
            @Schema(description = "要查看的已发布版本") @NotNull @Positive Integer sourceVersion) {
    }
}
