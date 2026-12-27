package sm.domain.sys.base.numberrule.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "切换默认规则时同时确认目标规则和当前引用，防止覆盖他人的切换")
public record NumberRuleDefaultForm(@Schema(description = "ID") @NotNull Long id,
        @Schema(description = "规则版本") @NotNull Integer version,
        @Schema(description = "编号引用版本") @NotNull Integer referenceVersion) {
}
