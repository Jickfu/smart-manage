package sm.domain.sys.development.billconversion.util;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 浏览器请求和应用方案中的转换规则共用输入边界，持久化快照沿用原有配置。 */
public final class ConversionJson {
    private ConversionJson() {
    }

    public static JsonMapper strictReader(JsonMapper defaults) {
        // 映射分支内的条件可以调用八层公式，每层含对象和依赖数组，最深的参数声明约需 28 层。
        // 与单据交付使用相同的解析上限，表达式深度和展开后的执行预算仍由编译器独立约束。
        var factory = defaults.tokenStreamFactory();
        var limits = factory.streamReadConstraints().rebuild().maxNestingDepth(32).build();
        return JsonMapper.builder(factory.rebuild().streamReadConstraints(limits).build())
                .addModules(defaults.registeredModules())
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .build();
    }
}
