package sm.domain.demo.office.travel.model.vo;

import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.sys.base.attachment.contract.AttachmentReference;

@Data
@Schema(description = "差旅报销单详情")
public class ExpenseDetailVO implements OfficeReferenceReader.Document {
    @Schema(description = "单据所属组织的显示名称")
    private String orgName;
    @Schema(description = "申请人姓名")
    private String applicantName;
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "编码")
    private String number;
    @Schema(description = "所属组织 ID")
    private Long orgId;
    @Schema(description = "出差人用户 ID")
    private Long applicantId;
    @Schema(description = "业务日期")
    private LocalDate bizDate;
    @Schema(description = "出发地")
    private String departure;
    @Schema(description = "目的地")
    private String destination;
    @Schema(description = "出差开始日期")
    private LocalDate startDate;
    @Schema(description = "出差结束日期")
    private LocalDate endDate;
    @Schema(description = "出差事由")
    private String reason;
    @Schema(description = "申请预计费用合计，单位元，保留两位小数，以十进制字符串传输")
    private String estimatedAmount;
    @Schema(description = "单据状态，取值见标准单据状态")
    private String billStatus;
    @Schema(description = "乐观锁版本，修改时必需")
    private Integer version;
    @Schema(description = "来源出差申请 ID")
    private Long sourceId;
    @Schema(description = "来源出差申请编号")
    private String sourceNumber;
    @Schema(description = "来源出差申请的本轮审批实例 ID")
    private Long sourceInstanceId;
    @Schema(description = "实际费用合计，单位元，草稿未补录时为零，以十进制字符串传输")
    private String actualAmount;
    @Schema(description = "实际费用，生成新草稿时为空明细")
    private List<TravelCostVO> entries = List.of();
    @Schema(description = "原始票据附件")
    private List<AttachmentReference> attachments = List.of();
}
