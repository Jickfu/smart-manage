package sm.domain.sys.development.billdesign.model.form;

import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

/** 标准入口沿用原操作授权。自定义操作独立登记权限并绑定服务端已部署的处理器。 */
@Schema(description = "操作及按钮配置")
public record BillActionForm(
        @Schema(description = "稳定操作编码") String id,
        @Schema(description = "按钮名称") String name,
        @Schema(description = "标准操作或 custom") String operation,
        @Schema(description = "是否启用") Boolean enabled,
        @Schema(description = "显示位置 edit、list 或 row") List<String> positions,
        @Schema(description = "图标键") String icon,
        @Schema(description = "处理器版本键") String handler,
        @Schema(description = "参数键到单头字段ID的映射") Map<String, String> bindings,
        @Schema(description = "自定义操作可用条件，依据已保存的单头字段判断") BillFieldRules.Condition enabledWhen) {

    public boolean custom() {
        return "custom".equals(operation);
    }

    public String permission() {
        return custom() ? "command_" + id : "validate".equals(operation) ? "save" : operation;
    }
}
