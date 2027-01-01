package sm.domain.sys.development.appworkspace.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;

@Schema(description = "应用资源的双版本差异与实际引用路径")
public record WorkspaceComparisonVO(
        @Schema(description = "可查的草稿与发布版本，DRAFT 表示已保存草稿") List<String> versions,
        @Schema(description = "比较基线，首次发布前为空") String baseline,
        @Schema(description = "目标版本") String candidate,
        @Schema(description = "属性级变化，单据字段、控件等按稳定标识对齐") List<Change> changes,
        @Schema(description = "所选版本的依赖和已发布资源的反向影响") List<Relation> relations,
        @Schema(description = "所选版本的扩展绑定及当前环境声明") WorkspaceExtensionsVO plugins,
        @Schema(description = "设计单据或基础资料的发布历史，其他资源为空") BillHistoryVO history,
        @Schema(description = "设计对象当前正式结构、现场结构与所选目标的对照") List<BillHistoryVO.Physical> physical) {
    @Schema(description = "一条结构化变更")
    public record Change(
            @Schema(description = "变化类别，新增、删除、修改或移动") String type,
            @Schema(description = "所属模型分区") String section,
            @Schema(description = "属性路径，优先使用稳定标识") String path,
            @Schema(description = "变更前的显示值") String before,
            @Schema(description = "变更后的显示值") String after) {
    }

    @Schema(description = "显式依赖路径，反向影响以已发布消费者为依据")
    public record Relation(
            @Schema(description = "为真表示反向影响，否则表示直接依赖") boolean reverse,
            @Schema(description = "从所选资源起到当前节点的资源编码路径") List<String> path,
            @Schema(description = "目标或消费方，受限或缺失时为空") WorkspaceResourceVO resource,
            @Schema(description = "节点所在的实际版本，可能为空") String version,
            @Schema(description = "引用关系约束的提供方版本，动态关系为空") String requiredVersion,
            @Schema(description = "字段、转换端、方案成员或流程节点定位") String location,
            @Schema(description = "分析结论，阻断、复核、提示或依赖") String severity,
            @Schema(description = "契约风险或绑定说明") String reason) {
    }
}
