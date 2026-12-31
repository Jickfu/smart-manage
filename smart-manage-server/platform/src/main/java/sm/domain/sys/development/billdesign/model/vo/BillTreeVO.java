package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;

@Schema(description = "业务对象的导航节点和引用选择列")
public record BillTreeVO(
        @Schema(description = "业务对象类型，单据或基础资料") String objectKind,
        @Schema(description = "资料结构，普通对象为 FLAT") String structure,
        @Schema(description = "有权访问的节点，按父级标识组织") List<Node> nodes,
        @Schema(description = "资料额外公开的属性列") List<Column> columns) {
    @Schema(description = "资料导航节点")
    public record Node(
            @Schema(description = "ID") Long id,
            @Schema(description = "上级 ID") Long parentId,
            @Schema(description = "节点编码") String number,
            @Schema(description = "节点名称") String name,
            @Schema(description = "是否启用") boolean enabled) {
    }

    @Schema(description = "资料引用选择列")
    public record Column(
            @Schema(description = "稳定属性路径") String id,
            @Schema(description = "字段名称") String name,
            @Schema(description = "字段类型") String type,
            @Schema(description = "公开枚举列的编码与显示名，包含历史停用项") List<BillDescriptor.Choice> options) {
    }
}
