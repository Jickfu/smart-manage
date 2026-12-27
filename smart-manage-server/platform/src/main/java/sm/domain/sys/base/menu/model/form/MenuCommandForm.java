package sm.domain.sys.base.menu.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "菜单启停或删除时确认的记录与版本")
public record MenuCommandForm(@Schema(description = "ID") @NotNull(message = "菜单ID不能为空") Long id,
        @Schema(description = "确认操作时的菜单版本") @NotNull(message = "菜单版本不能为空") Integer version) {
}
