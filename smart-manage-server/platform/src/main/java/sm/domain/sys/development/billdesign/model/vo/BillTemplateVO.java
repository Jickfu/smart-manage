package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;

@Schema(description = "业务模板目录")
public record BillTemplateVO(
        @Schema(description = "模板编码") String number,
        @Schema(description = "模板名称") String name,
        @Schema(description = "说明") String description,
        @Schema(description = "可用范围") String coverage,
        @Schema(description = "来源对象键") String sourceKey,
        @Schema(description = "对象类别") String objectKind,
        @Schema(description = "模板版本") int revision,
        @Schema(description = "来源发布版本") int publishedVersion,
        @Schema(description = "启用状态") boolean enabled,
        @Schema(description = "目录并发版本") int version,
        @Schema(description = "已引用对象键") List<String> consumers) {

    @Schema(description = "可独立复制的已发布设计对象")
    public record Option(
            @Schema(description = "对象键") String objectKey,
            @Schema(description = "发布名称") String name,
            @Schema(description = "对象类别") String objectKind,
            @Schema(description = "当前发布版本") int publishedVersion) {
    }

    @Schema(description = "来源设计预览")
    public record Preview(
            @Schema(description = "已发布定义") BillDefinitionForm definition,
            @Schema(description = "依赖资源及插件") List<String> dependencies) {
    }

    @Schema(description = "模板变更及独立复制来源")
    public record Review(
            @Schema(description = "原对象键") String sourceKey,
            @Schema(description = "复制时的原对象发布版本") int publishedVersion,
            @Schema(description = "使用的业务模板编码，独立副本为空") String number,
            @Schema(description = "最近随本地设计发布采用的版本") Integer adopted,
            @Schema(description = "已合并待发布版本") Integer pending,
            @Schema(description = "最新可用版本") Integer revision,
            @Schema(description = "更新状态说明") String message,
            @Schema(description = "变更清单") List<Change> changes,
            @Schema(description = "合入后需要分配物理表的新增分录") List<NewTable> newTables) {
    }

    @Schema(description = "新增分录的表名建议")
    public record NewTable(
            @Schema(description = "实体标识") String id,
            @Schema(description = "分录名称") String name,
            @Schema(description = "建议表名") String tableName,
            @Schema(description = "仅选用模板时生效的冲突路径，空表示无冲突") String conflictPath) {
    }

    @Schema(description = "模板属性三方比较")
    public record Change(
            @Schema(description = "属性路径") String path,
            @Schema(description = "原模板内容") String base,
            @Schema(description = "本地值") String local,
            @Schema(description = "新模板值") String incoming,
            @Schema(description = "处理建议 LOCAL、TEMPLATE、CONFLICT、SAME") String action) {
    }
}
