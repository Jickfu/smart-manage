package sm.domain.demo.office.travel.model.form;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "出差申请保存内容")
public class TravelSaveForm {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "已有出差单的乐观锁版本")
    private Integer version;
    @Schema(description = "客户端出差草稿 UUID")
    @NotNull
    private java.util.UUID clientKey;
    @Schema(description = "新单打开时所属组织 ID")
    private Long expectedOrgId;
    @Schema(description = "业务日期")
    @NotNull
    private LocalDate bizDate;
    @Schema(description = "出发地")
    @NotBlank
    @Size(max = 100)
    private String departure;
    @Schema(description = "目的地")
    @NotBlank
    @Size(max = 100)
    private String destination;
    @Schema(description = "出差开始日期")
    @NotNull
    private LocalDate startDate;
    @Schema(description = "出差结束日期")
    @NotNull
    private LocalDate endDate;
    @Schema(description = "出差事由")
    @NotBlank
    @Size(max = 1000)
    private String reason;
    @Schema(description = "预计费用明细")
    @NotNull
    @Valid
    @Size(min = 1, max = 100)
    private List<@NotNull TravelCostForm> entries;
}
