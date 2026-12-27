package sm.domain.sys.base.basicdata.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "基础资料分类或节点的启停、删除命令")
public record BasicDataCommandForm(@Schema(description = "ID") @NotNull(message = "基础资料ID不能为空") Long id,
        @Schema(description = "确认命令时的版本") @NotNull(message = "基础资料版本不能为空") Integer version) {
}
