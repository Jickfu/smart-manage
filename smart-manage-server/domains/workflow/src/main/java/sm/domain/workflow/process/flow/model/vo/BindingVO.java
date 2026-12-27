package sm.domain.workflow.process.flow.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "组织流程方案信息")
public class BindingVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "流程定义标识")
    private Long definitionId;
    @Schema(description = "不可变发布版本标识")
    private Long releaseId;
    @Schema(description = "受限发布版本的自动执行授权，普通版本为空")
    private Boolean automationAuthorized;
    @Schema(description = "来源业务标识")
    private String businessType;
    @Schema(description = "名称")
    private String name;
    @Schema(description = "业务组织标识，方案为空时适用于全部组织")
    private Long orgId;
    @Schema(description = "组织名称")
    private String orgName;
    @Schema(description = "流程名称")
    private String definitionName;
    @Schema(description = "发布版本号，零表示尚未发布")
    private Integer publishedVersion;
    @Schema(description = "是否包含下级组织")
    private Boolean includeChildren;
    @Schema(description = "匹配优先级，数值越大优先级越高")
    private Integer priority;
    @Schema(description = "启动条件树 JSON，空表示不限制")
    private String condition;
    @Schema(description = "是否启用")
    private Boolean enabled;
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
