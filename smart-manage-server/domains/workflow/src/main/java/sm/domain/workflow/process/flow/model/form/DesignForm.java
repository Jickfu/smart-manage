package sm.domain.workflow.process.flow.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "流程草稿")
public class DesignForm {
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
    @Schema(description = "乐观锁版本号")
    private Integer version;
    @Schema(description = "首次保存时所属的应用开发分组")
    private Long workspaceGroupId;
}
