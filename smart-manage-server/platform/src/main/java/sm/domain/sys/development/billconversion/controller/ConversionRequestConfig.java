package sm.domain.sys.development.billconversion.controller;

import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionIdForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPageForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.form.ConversionValidateForm;
import sm.domain.sys.development.billconversion.model.form.DrawOptionsForm;
import sm.domain.sys.development.billconversion.model.form.DrawSourcesForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushOptionsForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;
import sm.domain.sys.development.billconversion.util.ConversionJson;

/** 仅收紧转换请求的 JSON 读取。响应、持久化快照和其他模块继续使用原有配置。 */
@Configuration(proxyBeanMethods = false)
class ConversionRequestConfig implements WebMvcConfigurer {
    private static final List<Class<?>> REQUESTS = List.of(ConversionPageForm.class, ConversionIdForm.class, ConversionSaveForm.class,
            ConversionPublishForm.class, ConversionValidateForm.class, ConversionSourceForm.class, ConversionConstantForm.class, ConversionSimulationForm.class,
            DrawOptionsForm.class, DrawSourcesForm.class, PushOptionsForm.class, PushExecuteForm.class, PushRelationsForm.class);

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        builder.configureMessageConverters(converter -> {
            if (converter instanceof JacksonJsonHttpMessageConverter json) {
                var mapper = ConversionJson.strictReader(json.getMapper());
                for (var request : REQUESTS) {
                    json.registerMappersForType(request, readers -> json.getSupportedMediaTypes().forEach(type -> readers.put(type, mapper)));
                }
            }
        });
    }
}
