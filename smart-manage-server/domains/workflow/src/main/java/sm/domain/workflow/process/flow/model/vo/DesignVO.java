package sm.domain.workflow.process.flow.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "流程定义草稿信息")
public class DesignVO {
    @Schema(description = "详情中已绑定的单据定义，不受新建候选范围影响")
    private BusinessVO boundBusiness;
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "流程编码")
    private String code;
    @Schema(description = "名称")
    private String name;
    @Schema(description = "来源业务标识")
    private String businessType;
    @Schema(description = "含节点、连线、变量及布局的流程图 JSON")
    private String model;
    @Schema(description = "发布版本号，零表示尚未发布")
    private Integer publishedVersion;
    @Schema(description = "创建者标识")
    private Long creatorId;
    @Schema(description = "受限发布版本的自动执行授权，普通版本为空")
    private Boolean automationAuthorized;
    @Schema(description = "创建人姓名")
    private String createUserName;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "修改人姓名")
    private String updateUserName;
    @Schema(description = "修改时间")
    private LocalDateTime updateTime;
    @Schema(description = "乐观锁版本号")
    private Integer version;
}
