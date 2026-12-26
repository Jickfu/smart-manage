package sm.domain.demo.office.travel.model.form;

import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "补录差旅报销单草稿")
public class ExpenseSaveForm {
    @Schema(description = "ID")
    @NotNull
    private Long id;
    @Schema(description = "当前报销单乐观锁版本")
    @NotNull
    private Integer version;
    @Schema(description = "实际费用明细，可为空")
    @NotNull
    @Valid
    @Size(max = 100)
    private List<@NotNull TravelCostForm> entries;
    @Schema(description = "票据附件 ID 列表")
    @NotNull
    @Size(max = 50)
    private List<@NotNull @Positive Long> attachmentIds = List.of();
    @Schema(description = "附件 ID 对应的临时上传会话")
    private Map<Long, String> attachmentUploadSessions = Map.of();
}
