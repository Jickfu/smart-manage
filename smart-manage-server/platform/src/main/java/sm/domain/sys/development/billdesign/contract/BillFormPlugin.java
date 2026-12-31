package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Set;

/**
 * 由提供前端编辑界面插件的模块通过 Bean 登记相同的稳定键。仅声明设计时的参数和类型，
 * 不加载脚本或组件路径。浏览器的联动结果与普通用户输入遵循同一写入校验。
 */
public record BillFormPlugin(String key, String name, List<String> events, List<BillOperationPlugin.Parameter> parameters) {
    private static final Set<String> EXTENDED = Set.of("form.buttonClick", "form.beforeOperation", "form.afterOperation",
            "form.beforeAddRow", "form.afterAddRow", "form.beforeCopyRow", "form.afterCopyRow",
            "form.beforeDeleteRow", "form.afterDeleteRow", "form.beforeMoveRow", "form.afterMoveRow",
            "form.beforeReference", "form.afterReference", "form.beforeUpload", "form.afterUpload",
            "form.beforeRemoveAttachment", "form.afterRemoveAttachment",
            "list.buttonClick", "list.beforeOperation", "list.afterOperation");

    /** 单据与方案包共用版本判断，原有界面事件沿用旧格式。 */
    public static boolean extended(String event) {
        return event != null && EXTENDED.contains(event);
    }

    public BillFormPlugin(String key, String name, List<BillOperationPlugin.Parameter> parameters) {
        this(key, name, List.of("form.change"), parameters);
    }

    public BillFormPlugin {
        events = List.copyOf(events);
        parameters = List.copyOf(parameters);
    }
}
