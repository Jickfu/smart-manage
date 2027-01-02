package sm.domain.sys.development.appworkspace.model.vo;

import java.time.LocalDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用投用检查结果，只反映检查时点的发布与授权配置")
public record WorkspaceReadinessVO(
        @Schema(description = "是否按上线后的状态预测") boolean forecast,
        @Schema(description = "核对的人员和组织名称") String subject,
        @Schema(description = "本应用可检查的单据与资料") List<Choice> objects,
        @Schema(description = "具备报表目录及设计查看权时可检查的发布报表") List<Choice> reports,
        @Schema(description = "逐项检查结果") List<Item> items,
        @Schema(description = "有权核对的具体任务") List<Task> tasks,
        @Schema(description = "在当前浏览器核对的已发布界面处理器") List<Client> clients,
        @Schema(description = "本次只读检查时间") LocalDateTime checkedAt) {

    @Schema(description = "已发布的具体任务，编码在来源及场景内唯一")
    public record Task(@Schema(description = "检查场景") String scenario,
            @Schema(description = "来源业务对象或报表编码") String source,
            @Schema(description = "转换规则、操作或打印模板编码") String key,
            @Schema(description = "任务名称") String name,
            @Schema(description = "任务所属资源的发布版本") int version) {
    }

    @Schema(description = "已启用的前端处理器，仅含注册键及绑定位置")
    public record Client(@Schema(description = "所属业务对象编码") String source,
            @Schema(description = "业务对象的发布版本") int version,
            @Schema(description = "处理器绑定标识") String id,
            @Schema(description = "前端处理器注册键") String key,
            @Schema(description = "触发事件") String event) {
    }

    @Schema(description = "开发应用的业务对象或报表")
    public record Choice(@Schema(description = "对象编码") String key,
            @Schema(description = "对象名称") String name,
            @Schema(description = "本地设计ID") String designId) {
    }

    @Schema(description = "本次检查的可定位问题或通过依据")
    public record Item(@Schema(description = "检查结果") String status,
            @Schema(description = "检查项目") String check,
            @Schema(description = "对象名称") String name,
            @Schema(description = "对象编码") String code,
            @Schema(description = "判断依据") String reason,
            @Schema(description = "对应的维护功能标识") String location,
            @Schema(description = "稳定配置路径") String path,
            @Schema(description = "检查时对应的资源发布版本") Integer version,
            @Schema(description = "维护页可识别的绑定标识") String binding) {
        public Item(String status, String check, String name, String code, String reason, String location) {
            this(status, check, name, code, reason, location, null, null, null);
        }
    }
}
