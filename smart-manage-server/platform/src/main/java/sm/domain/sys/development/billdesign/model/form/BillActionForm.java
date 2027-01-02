package sm.domain.sys.development.billdesign.model.form;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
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
        @Schema(description = "参数键到字段ID的映射") Map<String, String> bindings,
        @Schema(description = "自定义操作可用条件，依据已保存的单头字段判断") BillFieldRules.Condition enabledWhen,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "批量提交方式 EACH 逐单、GROUP 整组") String batchMode,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "最终提交后发送本人站内通知") Boolean notifyAfterCommit,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "处理器成功后按顺序执行的服务") List<Step> steps) {

    public BillActionForm(String id, String name, String operation, Boolean enabled, List<String> positions, String icon, String handler,
            Map<String, String> bindings, BillFieldRules.Condition enabledWhen) {
        this(id, name, operation, enabled, positions, icon, handler, bindings, enabledWhen, null, null, null);
    }

    @Schema(description = "同一次操作内的计算服务步骤")
    public record Step(
            @Schema(description = "步骤标识") String id,
            @Schema(description = "有版本的服务键") String handler,
            @Schema(description = "运行实体ID") String entityId,
            @Schema(description = "当前实体条件") BillFieldRules.Condition when,
            @Schema(description = "输入参数") Map<String, Input> inputs,
            @Schema(description = "回填参数到字段ID，未回填的结果可供后序步骤引用") Map<String, String> outputs) {
    }

    @Schema(description = "操作服务输入")
    public record Input(
            @Schema(description = "FIELD、SUM、LITERAL、CONTEXT 或 OUTPUT") String kind,
            @Schema(description = "字段ID、上下文变量或步骤输出标识") String source,
            @Schema(description = "授权引用属性") String property,
            @Schema(description = "固定值") Object literal) {
    }

    public boolean extended() {
        return "fillRemaining.v1".equals(handler) || batchMode != null || notifyAfterCommit != null || steps != null;
    }

    public boolean custom() {
        return "custom".equals(operation);
    }

    public String permission() {
        return custom() ? "command_" + id : "validate".equals(operation) ? "save" : operation;
    }
}
