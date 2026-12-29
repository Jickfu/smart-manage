package sm.domain.sys.development.billdesign.plugin;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;

@Component
class TrimTextPlugin implements BillOperationPlugin {
    public String key() {
        return "trimText";
    }

    public String name() {
        return "去除文本首尾空格";
    }

    public List<String> events() {
        return List.of("save.beforeWrite", "submit.beforeWrite");
    }

    public List<Parameter> parameters() {
        return List.of(new Parameter("text", "文本字段", List.of("TEXT")));
    }

    @Override
    public boolean supportsPreparation() {
        return true;
    }

    public Map<String, Object> apply(Invocation invocation) {
        String value = (String) invocation.arguments().get("text");
        return value == null ? Map.of() : Map.of("text", value.strip());
    }
}
