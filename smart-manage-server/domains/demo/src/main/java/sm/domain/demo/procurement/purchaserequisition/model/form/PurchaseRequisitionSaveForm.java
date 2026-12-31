package sm.domain.demo.procurement.purchaserequisition.model.form;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "采购申请保存输入表单")
@Data
public class PurchaseRequisitionSaveForm {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "乐观锁版本号；修改已有记录时须提交读取到的版本")
    private Integer version;
    @Schema(description = "新增页初始化时返回的组织 ID，首次保存和直接提交时必填")
    private Long expectedOrgId;
    @Schema(description = "主题")
    @NotBlank(message = "主题不能为空")
    @Size(max = 255, message = "主题不能超过255个字符")
    private String subject;
    @Schema(description = "业务日期")
    @NotNull(message = "业务日期不能为空")
    private LocalDate bizDate;
    @Schema(description = "需求日期")
    private LocalDate requiredDate;
    @Schema(description = "申请原因")
    @Size(max = 1000, message = "申请原因不能超过1000个字符")
    private String reason;
    /**
     * 包含原正式附件和待确认的新附件。省略正式附件不表示删除。
     */
    @Schema(description = "附件 ID 列表")
    private List<@NotNull(message = "附件ID不能为空") Long> attachmentIds = List.of();
    /**
     * 临时附件 ID 到上传会话 ID 的映射
     */
    @Schema(description = "附件上传会话映射，键为附件 ID，值为上传会话标识；用于确认临时附件归属")
    private Map<Long, String> attachmentUploadSessions = Map.of();
    @Schema(description = "本次明确移除的已保存明细 ID，防止未完整加载时误删")
    private List<@NotNull(message = "待移除明细ID不能为空") Long> removedEntryIds = List.of();
    @Schema(description = "明细列表")
    @NotEmpty(message = "采购申请至少需要一条明细")
    private List<@Valid @NotNull(message = "采购明细不能为空") PurchaseRequisitionEntryForm> entries;
}
