package sm.domain.sys.development.billconversion.controller;

import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionIdForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPageForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.form.ConversionValidateForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushOptionsForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;

/** 仅收紧转换请求的 JSON 读取。响应、持久化快照和其他模块继续使用原有配置。 */
@Configuration(proxyBeanMethods = false)
class ConversionRequestConfig implements WebMvcConfigurer {
    private static final List<Class<?>> REQUESTS = List.of(ConversionPageForm.class, ConversionIdForm.class, ConversionSaveForm.class,
            ConversionPublishForm.class, ConversionValidateForm.class, ConversionSourceForm.class, ConversionConstantForm.class, ConversionSimulationForm.class, PushOptionsForm.class, PushExecuteForm.class, PushRelationsForm.class);

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        builder.configureMessageConverters(converter -> {
            if (converter instanceof JacksonJsonHttpMessageConverter json) {
                var mapper = strictReader(json.getMapper());
                for (var request : REQUESTS) {
                    json.registerMappersForType(request, readers -> json.getSupportedMediaTypes().forEach(type -> readers.put(type, mapper)));
                }
            }
        });
    }

    private static JsonMapper strictReader(JsonMapper defaults) {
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
