package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "删除未发布流程草稿")
public record DesignDeleteForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "乐观锁版本号") @NotNull Integer version) {
}
