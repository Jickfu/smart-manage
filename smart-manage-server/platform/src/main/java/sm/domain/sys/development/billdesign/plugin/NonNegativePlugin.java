package sm.domain.sys.development.billdesign.plugin;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Component
class NonNegativePlugin implements BillOperationPlugin {
    public String key() {
        return "nonNegative";
    }

    public String name() {
        return "校验数值非负";
    }

    public List<String> events() {
        return List.of("save.validate", "submit.validate");
    }

    public List<Parameter> parameters() {
        return List.of(new Parameter("value", "数值字段", List.of("DECIMAL", "INTEGER")));
    }

    @Override
    public boolean supportsPreparation() {
        return true;
    }

    public Map<String, Object> apply(Invocation invocation) {
        String value = (String) invocation.arguments().get("value");
        if (value != null && new BigDecimal(value).signum() < 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "数值不能为负数");
        }
        return Map.of();
    }
}
