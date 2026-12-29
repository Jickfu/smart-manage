package sm.domain.sys.development.billconversion.util;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 浏览器请求和应用方案中的转换规则共用输入边界，持久化快照沿用原有配置。 */
public final class ConversionJson {
    private ConversionJson() {
    }

    public static JsonMapper strictReader(JsonMapper defaults) {
        // 合法请求可包含映射、条件、函数和参数。解析器先限深，避免递归 Value 在结构校验前耗尽调用栈。
        var factory = defaults.tokenStreamFactory();
        var limits = factory.streamReadConstraints().rebuild().maxNestingDepth(16).build();
        return JsonMapper.builder(factory.rebuild().streamReadConstraints(limits).build())
                .addModules(defaults.registeredModules())
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .build();
    }
}
