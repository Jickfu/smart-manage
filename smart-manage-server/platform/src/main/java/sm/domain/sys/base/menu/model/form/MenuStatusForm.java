package sm.domain.sys.base.menu.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "菜单批量启停命令")
public record MenuStatusForm(@Schema(description = "待启停的菜单及原始版本") @NotEmpty List<@Valid @NotNull MenuCommandForm> items) {
}
