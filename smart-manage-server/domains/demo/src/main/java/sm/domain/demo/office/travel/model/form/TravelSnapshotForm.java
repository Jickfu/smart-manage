package sm.domain.demo.office.travel.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "出差单本轮材料查询")
public record TravelSnapshotForm(@Schema(description = "ID") @NotNull Long id, @Schema(description = "流程实例 ID") @NotNull Long instanceId) {
}
