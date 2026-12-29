package sm.domain.sys.development.billconversion.plugin;

import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 在取值前校验源单必需的文字说明。 */
@Component
class RequireSourceText implements ConversionPlugin {
    @Override
    public Definition definition() {
        return new Definition("conversion.requireText.v1", "检查源单文本非空", Stage.BEFORE, Map.of("text", "TEXT"), Set.of(), true);
    }

    @Override
    public Map<String, Object> apply(Map<String, Object> arguments) {
        if (!(arguments.get("text") instanceof String text) || text.isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "绑定的源单文本不能为空");
        }
        return Map.of();
    }
}
