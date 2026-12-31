package sm.domain.sys.development.billdesign.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "单据分页条件")
public class BillListForm extends PageForm {
    @Schema(description = "对象业务键")
    private String objectKey;
    @Schema(description = "页面所用的发布版本")
    private Integer publishedVersion;
    @Schema(description = "按照发布的快捷搜索字段与匹配方式查询")
    private String keyword;
    @Schema(description = "资料树或分组树当前节点，空表示全部")
    private Long treeNodeId;
    @Schema(description = "树形资料是否包含当前节点")
    private boolean includeNode = true;
    @Schema(description = "树形或分组资料是否包含下级")
    private boolean includeChildren = true;
}
