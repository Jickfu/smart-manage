package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "设计器可用应用和插件目录")
public record BillCatalogVO(
        @Schema(description = "可设计单据的应用") List<App> apps,
        @Schema(description = "已注册的扩展") List<Plugin> plugins) {
    @Schema(description = "应用归属")
    public record App(
            @Schema(description = "领域编码") String domain,
            @Schema(description = "应用编码") String app,
            @Schema(description = "应用名称") String name) {

    }

    @Schema(description = "插件契约")
    public record Plugin(
            @Schema(description = "插件键") String key,
            @Schema(description = "插件名称") String name,
            @Schema(description = "支持的事件") List<String> events,
            @Schema(description = "需要绑定的参数") List<Parameter> parameters) {

    }

    @Schema(description = "插件参数约束")
    public record Parameter(
            @Schema(description = "参数键") String key,
            @Schema(description = "参数名称") String name,
            @Schema(description = "允许的字段类型") List<String> types) {

    }
}
