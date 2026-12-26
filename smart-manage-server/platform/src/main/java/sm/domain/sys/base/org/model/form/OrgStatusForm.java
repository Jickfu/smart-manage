package sm.domain.sys.base.org.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "组织批量状态操作，携带用户选中时的原始版本")
public record OrgStatusForm(@Schema(description = "待操作的组织及原始版本") @NotEmpty @Valid List<@NotNull Item> items) {
    @Schema(description = "组织状态操作目标")
    public record Item(@Schema(description = "ID") @NotNull Long id,
            @Schema(description = "乐观锁版本号") @NotNull Integer version) {
    }
}
