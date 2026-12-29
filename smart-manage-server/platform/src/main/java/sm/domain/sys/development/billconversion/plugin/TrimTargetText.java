package sm.domain.sys.development.billconversion.plugin;

import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.domain.sys.development.billdesign.contract.BillScript;
import sm.domain.sys.development.billdesign.contract.BillScriptFactory;

/** 复用单据脚本沙箱。脚本仅接收参数，不注册为单据保存插件。 */
@Component
class TrimTargetText implements ConversionPlugin {
    @BillScript(key = "conversion.trimText.v1", name = "去除目标文本首尾空格", events = "conversion.after", supportsPreparation = true, parameters = @BillScript.Param(key = "text", name = "目标文本", types = "TEXT"), source = "return fields.text == null ? {} : {text: fields.text.trim()};")
    private static class Script {
    }

    private final BillScriptFactory.Program script;

    TrimTargetText(BillScriptFactory factory) {
        script = factory.create(Script.class);
    }

    @Override
    public Definition definition() {
        return new Definition(script.key(), script.name(), Stage.AFTER, Map.of("text", "TEXT"), Set.of("text"), script.supportsPreparation());
    }

    @Override
    public String kind() {
        return "SCRIPT";
    }

    @Override
    public Map<String, Object> apply(Map<String, Object> arguments) {
        return script.evaluate(arguments);
    }
}
