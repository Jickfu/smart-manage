package sm.domain.sys.development.appworkspace.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用投用检查结果，只反映检查时点的发布与授权配置")
public record WorkspaceReadinessVO(
        @Schema(description = "是否按上线后的状态预测") boolean forecast,
        @Schema(description = "核对的人员和组织名称") String subject,
        @Schema(description = "本应用可检查的单据与资料") List<Choice> objects,
        @Schema(description = "具备报表目录及设计查看权时可检查的发布报表") List<Choice> reports,
        @Schema(description = "逐项检查结果") List<Item> items) {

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
            @Schema(description = "对应的维护功能标识") String location) {
    }
}
