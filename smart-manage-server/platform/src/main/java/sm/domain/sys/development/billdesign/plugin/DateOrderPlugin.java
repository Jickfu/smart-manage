package sm.domain.sys.development.billdesign.plugin;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Component
class DateOrderPlugin implements BillOperationPlugin {
    public String key() {
        return "dateOrder";
    }

    public String name() {
        return "校验起止日期";
    }

    public List<String> events() {
        return List.of("save.validate", "submit.validate", "enable.validate");
    }

    public List<Parameter> parameters() {
        return List.of(new Parameter("start", "开始日期", List.of("DATE")), new Parameter("end", "结束日期", List.of("DATE")));
    }

    @Override
    public boolean supportsPreparation() {
        return true;
    }

    public Map<String, Object> apply(Invocation invocation) {
        var start = (String) invocation.arguments().get("start");
        var end = (String) invocation.arguments().get("end");
        if (start != null && end != null && LocalDate.parse(start).isAfter(LocalDate.parse(end))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "结束日期不能早于开始日期");
        }
        return Map.of();
    }
}
