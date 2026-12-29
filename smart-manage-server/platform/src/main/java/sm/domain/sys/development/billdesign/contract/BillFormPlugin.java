package sm.domain.sys.development.billdesign.contract;

import java.util.List;

/**
 * 由提供前端编辑界面插件的模块通过 Bean 登记相同的稳定键。仅声明设计时的参数和类型，
 * 不加载脚本或组件路径。浏览器的联动结果与普通用户输入遵循同一写入校验。
 */
public record BillFormPlugin(String key, String name, List<String> events, List<BillOperationPlugin.Parameter> parameters) {
    public BillFormPlugin(String key, String name, List<BillOperationPlugin.Parameter> parameters) {
        this(key, name, List.of("form.change"), parameters);
    }

    public BillFormPlugin {
        events = List.copyOf(events);
        parameters = List.copyOf(parameters);
    }
}
