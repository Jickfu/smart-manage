package sm.domain.sys.development.billconversion.model.vo;

import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "已部署的转换插件")
public record ConversionPluginVO(
        @Schema(description = "插件版本键") String key,
        @Schema(description = "插件名称") String name,
        @Schema(description = "转换前或映射完成阶段") String stage,
        @Schema(description = "实现类型") String kind,
        @Schema(description = "允许在试算中执行") boolean safe,
        @Schema(description = "参数名和字段类型") Map<String, String> parameters,
        @Schema(description = "可回填的参数名") List<String> writes) {

}
