package sm.domain.sys.base.numberrule.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "批量启停时确认的编号规则及版本")
public record NumberRuleStatusForm(@Schema(description = "本次操作的规则快照") @NotEmpty List<@Valid @NotNull Item> items) {
    @Schema(description = "确认启停时的规则与版本")
    public record Item(@Schema(description = "ID") @NotNull Long id,
            @Schema(description = "规则版本") @NotNull Integer version) {
    }
}
