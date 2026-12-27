package sm.infrastructure.json;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ext.javatime.deser.LocalDateDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalDateTimeDeserializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.module.SimpleModule;

import sm.infrastructure.json.deserializer.LongJsonDeserializer;
import sm.infrastructure.json.serializer.LongJsonSerializer;

/**
 * JSON 全局配置（Jackson 3）
 *
 * @author Chekfu
 */
@Configuration
public class JsonConfig {

    // 严格解析使用自然年 uuuu，避免把无效生日折算到月末或将日志查询的 24 点移至次日。
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATETIME_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withResolverStyle(ResolverStyle.STRICT);

    @Bean
    public JsonMapperBuilderCustomizer customizer() {
        return builder -> {
            // 日期格式化模块（Jackson 3 内置 JSR-310，无需额外依赖）
            SimpleModule dateModule = new SimpleModule("dateModule");
            dateModule.addSerializer(new LocalDateTimeSerializer(DATETIME_FORMATTER));
            dateModule.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(DATETIME_FORMATTER));
            dateModule.addSerializer(new LocalDateSerializer(DATE_FORMATTER));
            dateModule.addDeserializer(LocalDate.class, new LocalDateDeserializer(DATE_FORMATTER));
            builder.addModule(dateModule);

            // Long 转 String 模块，防止JS丢失精度
            SimpleModule longModule = new SimpleModule("longModule");
            longModule.addSerializer(Long.class, LongJsonSerializer.INSTANCE);
            longModule.addDeserializer(Long.class, LongJsonDeserializer.INSTANCE);
            builder.addModule(longModule);
        };
    }

}
