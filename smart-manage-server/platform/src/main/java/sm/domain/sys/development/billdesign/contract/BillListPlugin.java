package sm.domain.sys.development.billdesign.contract;

import java.util.List;

/** 对应前端列表处理器的设计时声明，只能订阅列表事件。 */
public record BillListPlugin(String key, String name, List<String> events, List<BillOperationPlugin.Parameter> parameters) {
    public BillListPlugin {
        events = List.copyOf(events);
        parameters = List.copyOf(parameters);
    }
}
