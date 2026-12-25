package sm.domain.workflow.process.flow.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "组织适用方案")
public class BindingForm {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "名称")
    private String name;
    @Schema(description = "流程定义标识")
    private Long definitionId;
    @Schema(description = "不可变发布版本标识")
    private Long releaseId;
    @Schema(description = "业务组织标识，方案为空时适用于全部组织")
    private Long orgId;
    @Schema(description = "是否包含下级组织")
    private Boolean includeChildren;
    @Schema(description = "匹配优先级，数值越大优先级越高")
    private Integer priority;
    @Schema(description = "启动条件树 JSON，空表示不限制")
    private String condition;
    @Schema(description = "乐观锁版本号")
    private Integer version;
}
