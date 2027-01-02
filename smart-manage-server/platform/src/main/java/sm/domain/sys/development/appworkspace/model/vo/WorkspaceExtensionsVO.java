package sm.domain.sys.development.appworkspace.model.vo;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.model.vo.BillExecutionVO;

@Schema(description = "已授权的插件契约、使用位置和执行诊断")
public record WorkspaceExtensionsVO(
        @Schema(description = "按宿主类型和注册键区分的部署清单") List<Extension> extensions,
        @Schema(description = "所选版本的绑定，包含停用项") List<Binding> bindings,
        @Schema(description = "当前组织最近的正式操作记录") List<BillExecutionVO> executions) {
    @Schema(description = "本环境登记的扩展契约，不包含脚本文本或实现类名")
    public record Extension(
            @Schema(description = "宿主类型 BILL 或 RULE") String kind,
            @Schema(description = "注册键") String key,
            @Schema(description = "扩展名称") String name,
            @Schema(description = "编辑界面、列表界面、操作服务或转换扩展") String category,
            @Schema(description = "实现类型，前端处理器、服务实现或部署脚本") String provider,
            @Schema(description = "契约声明的实现版，空表示未声明") String version,
            @Schema(description = "支持的事件或转换阶段") List<String> events,
            @Schema(description = "参数名映射到允许的字段类型") Map<String, List<String>> parameters,
            @Schema(description = "声明可参与试算或写前准备，空表示不适用") Boolean preview) {
    }

    @Schema(description = "单个扩展绑定位置和参数标识，流程节点不返回人员、参数值或正文")
    public record Binding(
            @Schema(description = "所属资源") WorkspaceResourceVO owner,
            @Schema(description = "宿主的本地版本，DRAFT 表示已保存草稿") String version,
            @Schema(description = "插件注册键，流程脚本使用节点标识") String key,
            @Schema(description = "宿主内的稳定绑定标识") String id,
            @Schema(description = "事件、节点类型或阶段") String event,
            @Schema(description = "在定义列表内从一开始的声明顺序，流程节点不代表执行顺序") int position,
            @Schema(description = "该处绑定是否启用") boolean enabled,
            @Schema(description = "触发值改变事件的字段标识") String triggerId,
            @Schema(description = "参数名映射到字段标识") Map<String, String> fields,
            @Schema(description = "注册或契约诊断，空表示没有发现声明问题") String diagnostic,
            @Schema(description = "当前服务节点一小时内最近一次正式插件回调，空表示没有观测记录") Activity activity) {
    }

    @Schema(description = "一次插件回调结果，不代表业务事务结果")
    public record Activity(
            @Schema(description = "北京时间，精确到秒") LocalDateTime time,
            @Schema(description = "回调耗时，单位微秒") long micros,
            @Schema(description = "回调是否正常结束") boolean success) {
    }
}
