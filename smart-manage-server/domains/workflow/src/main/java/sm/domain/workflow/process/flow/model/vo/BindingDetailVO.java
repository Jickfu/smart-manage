package sm.domain.workflow.process.flow.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "组织流程方案详情")
public class BindingDetailVO {
    @Schema(description = "详情中已绑定的单据定义，不受新建候选范围影响")
    private BusinessVO boundBusiness;
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "方案名称")
    private String name;
    @Schema(description = "方案选用的流程")
    private BindingDefinitionVO definition;
    @Schema(description = "适用组织，全部组织时为空")
    private BindingOrganizationVO org;
    @Schema(description = "不可变发布版本标识")
    private Long releaseId;
    @Schema(description = "受限发布版本的自动执行授权，普通版本为空")
    private Boolean automationAuthorized;
    @Schema(description = "发布版本号")
    private Integer publishedVersion;
    @Schema(description = "是否包含下级组织")
    private Boolean includeChildren;
    @Schema(description = "匹配优先级，数值越大优先级越高")
    private Integer priority;
    @Schema(description = "启动条件树 JSON，空表示不限制")
    private String condition;
    @Schema(description = "是否启用")
    private Boolean enabled;
    @Schema(description = "乐观锁版本号")
    private Integer version;

    @Schema(description = "方案绑定的发布版本中的流程引用")
    public record BindingDefinitionVO(
            @Schema(description = "ID") Long id,
            @Schema(description = "发布时的流程名称") String name,
            @Schema(description = "来源业务标识") String businessType) {
    }

    @Schema(description = "方案保存时的组织引用")
    public record BindingOrganizationVO(
            @Schema(description = "ID") Long id,
            @Schema(description = "组织名称") String name) {
    }
}
