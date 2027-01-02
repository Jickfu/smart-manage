package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "设计器可用应用和插件目录")
public record BillCatalogVO(
        @Schema(description = "可设计单据的应用") List<App> apps,
        @Schema(description = "已注册的扩展") List<Plugin> plugins,
        @Schema(description = "已注册的操作处理器") List<Command> commands) {

    @Schema(description = "自定义操作处理器")
    public record Command(
            @Schema(description = "处理器版本键") String key,
            @Schema(description = "中文名") String name,
            @Schema(description = "字段参数") List<Parameter> parameters,
            @Schema(description = "允许回填的参数") List<String> writable,
            @Schema(description = "可用阶段，command.execute 主操作、command.service 后续步骤") List<String> events,
            @Schema(description = "可参加纯计算预览") boolean preparation) {
    }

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
            @Schema(description = "需要绑定的参数") List<Parameter> parameters,
            @Schema(description = "实现来源，CLIENT 前端处理器、JAVA 服务实现、SCRIPT 已部署脚本") String provider,
            @Schema(description = "提供方声明的实现版本，空表示未声明") String implementationVersion,
            @Schema(description = "服务实现是否允许写前准备，前端处理器为空") Boolean preparation) {
        public Plugin(String key, String name, List<String> events, List<Parameter> parameters) {
            this(key, name, events, parameters, "CLIENT", null, null);
        }
    }

    @Schema(description = "插件参数约束")
    public record Parameter(
            @Schema(description = "参数键") String key,
            @Schema(description = "参数名称") String name,
            @Schema(description = "允许的字段类型") List<String> types) {

    }
}
