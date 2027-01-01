package sm.domain.sys.development.billdesign.model.form;

import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "模板发布、设计复用及模板更新命令")
public final class BillTemplateForms {
    private BillTemplateForms() {
    }

    @Schema(description = "从已发布对象发布首版或新版模板，来源对象不可变更")
    public record Publish(
            @Schema(description = "模板编码") String number,
            @Schema(description = "目录并发版本，首次发布为空") Integer version,
            @Schema(description = "模板名称") String name,
            @Schema(description = "模板说明") String description,
            @Schema(description = "使用范围 APPLICATION、DOMAIN 或 ALL") String coverage,
            @Schema(description = "原对象业务键") String sourceKey,
            @Schema(description = "原对象当前发布版本") Integer publishedVersion) {
    }

    @Schema(description = "调整模板启停状态")
    public record Status(
            @Schema(description = "模板编码") String number,
            @Schema(description = "目录并发版本") Integer version,
            @Schema(description = "是否启用") Boolean enabled) {
    }

    @Schema(description = "选定来源发布版。模板和直接复制二选一")
    public record Source(
            @Schema(description = "模板编码，直接复制时为空") String number,
            @Schema(description = "直接复制的对象键，使用模板时为空") String sourceKey,
            @Schema(description = "指定模板版本或直接复制对象的发布版本") Integer revision) {
    }

    @Schema(description = "创建独立设计稿")
    public record Copy(
            @Schema(description = "复制来源") Source source,
            @Schema(description = "目标对象键") String objectKey,
            @Schema(description = "目标对象名称") String name,
            @Schema(description = "按来源实体标识指定目标表名") Map<String, String> tables,
            @Schema(description = "目标应用分组标识") Long workspaceGroupId) {
    }

    @Schema(description = "查看或确认模板变更")
    public record Update(
            @Schema(description = "目标对象键") String objectKey,
            @Schema(description = "本地草稿并发版本") Integer version,
            @Schema(description = "确认时指定待合入的模板版本") Integer revision,
            @Schema(description = "按差异路径指定 LOCAL 或 TEMPLATE") Map<String, String> choices,
            @Schema(description = "仅本次采用的新增分录表名，按实体标识提交") Map<String, String> tables) {
    }
}
