package sm.domain.sys.development.billconversion.plugin;

import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 只适用于须按源分录逐行追溯的转换。核对真实关联回执，空表或仅单头下推不能满足此策略。 */
@Component
class RequireLinkedRows implements ConversionPlugin.AfterLink {
    @Override
    public Definition definition() {
        return new Definition("conversion.requireLinkedRows.v1", "要求有可追溯的下推明细", Stage.AFTER_LINK, Map.of(), Set.of(), false);
    }

    @Override
    public void linked(Receipt receipt, Map<String, Object> arguments) {
        if (receipt.links().isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "未生成可以追溯到源分录的目标明细");
        }
    }
}
