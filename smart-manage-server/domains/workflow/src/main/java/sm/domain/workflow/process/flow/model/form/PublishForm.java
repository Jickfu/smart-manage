package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "发布流程定义表单")
public record PublishForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "乐观锁版本号") @NotNull Integer version) {
}
