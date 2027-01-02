package sm.domain.sys.development.billconversion.controller;

import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.ConversionIdForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPageForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.form.ConversionValidateForm;
import sm.domain.sys.development.billconversion.model.form.DrawOptionsForm;
import sm.domain.sys.development.billconversion.model.form.DrawSourcesForm;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushOptionsForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;
import sm.domain.sys.development.billconversion.util.ConversionJson;

/** 仅收紧转换请求的 JSON 读取。响应、持久化快照和其他模块继续使用原有配置。 */
@Configuration(proxyBeanMethods = false)
class ConversionRequestConfig implements WebMvcConfigurer {
    private static final List<Class<?>> REQUESTS = List.of(ConversionPageForm.class, ConversionIdForm.class, ConversionSaveForm.class,
            ConversionPublishForm.class, ConversionValidateForm.class, ConversionSourceForm.class, ConversionConstantForm.class, ConversionSimulationForm.class,
            DrawOptionsForm.class, DrawSourcesForm.class, PushBatchForm.class, PushOptionsForm.class, PushExecuteForm.class, PushRelationsForm.class);

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        builder.configureMessageConverters(converter -> {
            if (converter instanceof JacksonJsonHttpMessageConverter json) {
                var mapper = ConversionJson.strictReader(json.getMapper());
                // 文件没有本地数字 ID，布尔开关、版本和名称均须按声明类型提供，避免非零数字意外开启重复下推。
                var fileMapper = mapper.rebuild().disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                        .withCoercionConfig(LogicalType.Textual, config -> config
                                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                        .build();
                json.registerMappersForType(ConversionFileForm.class, readers -> json.getSupportedMediaTypes().forEach(type -> readers.put(type, fileMapper)));
                for (var request : REQUESTS) {
                    json.registerMappersForType(request, readers -> json.getSupportedMediaTypes().forEach(type -> readers.put(type, mapper)));
                }
            }
        });
    }
}
