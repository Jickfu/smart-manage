package sm.domain.sys.base.basicdata.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "基础资料节点批量启停命令")
public record BasicDataStatusForm(
        @Schema(description = "待启停的节点和原始版本") @NotEmpty List<@NotNull @Valid BasicDataCommandForm> items) {
}
