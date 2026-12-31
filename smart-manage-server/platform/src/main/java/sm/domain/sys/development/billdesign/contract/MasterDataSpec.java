package sm.domain.sys.development.billdesign.contract;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/** 始终按发布定义确定资料能力。字段使用稳定标识，避免修改标题后丢失分组和选择列。 */
@Schema(description = "业务基础资料的结构、作用域和引用视图")
public record MasterDataSpec(
        @Schema(description = "标准 FLAT、分组 GROUPED、树形 TREE") String structure,
        @Schema(description = "本组织使用 ORGANIZATION 或全局共享 GLOBAL") String scope,
        @Schema(description = "分组资料所绑定的单选引用字段标识") String groupFieldId,
        @Schema(description = "按顺序开放为候选列及引用属性的标量字段标识") List<String> lookupFields) {
    public boolean global() {
        return "GLOBAL".equals(scope);
    }

    public boolean tree() {
        return "TREE".equals(structure);
    }

    public boolean grouped() {
        return "GROUPED".equals(structure);
    }
}
