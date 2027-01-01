package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Choice;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.billdesign.contract.BillEvolution;

@Schema(description = "发布计划版本及最近一次核对结果")
public record ApplicationReleaseVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "计划并发版本") int version,
        @Schema(description = "复制应用或协同发布") Mode mode,
        @Schema(description = "来源领域与应用编码，以点分隔") String application,
        @Schema(description = "目标领域与应用编码，以点分隔") String target,
        @Schema(description = "应用名称") String name,
        @Schema(description = "当前状态") Status status,
        @Schema(description = "选中的成员及其映射") List<Choice> items,
        @Schema(description = "本次预检或执行的阻断原因") List<String> issues,
        @Schema(description = "按依赖顺序排列的资源变更") List<Step> steps,
        @Schema(description = "本次处理结果") String message) {
    @Schema(description = "发布计划状态")
    public enum Status {
        DRAFT, CHECKED, SUCCESS, FAILED
    }

    @Schema(description = "计划列表摘要")
    public record Summary(
            @Schema(description = "ID") Long id,
            @Schema(description = "计划并发版本") int version,
            @Schema(description = "复制应用或协同发布") Mode mode,
            @Schema(description = "来源领域与应用编码，以点分隔") String application,
            @Schema(description = "目标领域与应用编码，以点分隔") String target,
            @Schema(description = "应用名称") String name,
            @Schema(description = "当前状态") Status status,
            @Schema(description = "最后保存或执行时间") java.time.LocalDateTime updateTime,
            @Schema(description = "已选择的成员数") int count) {
    }

    @Schema(description = "预检或执行中的资源变更")
    public record Step(
            @Schema(description = "资源类型") Kind kind,
            @Schema(description = "资源键或编码") String key,
            @Schema(description = "资源名称") String name,
            @Schema(description = "目标先前的发布版本，尚未发布时为零") int previousVersion,
            @Schema(description = "预期发布版本") int version,
            @Schema(description = "依赖位置和变更说明") List<String> details,
            @Schema(description = "单据迁移核对结果，不含数据样本") BillEvolution evolution) {
        public Step(Kind kind, String key, String name, int previousVersion, int version, List<String> details) {
            this(kind, key, name, previousVersion, version, details, null);
        }
    }

    @Schema(description = "可选择的发布成员")
    public record Resource(
            @Schema(description = "资源类型") Kind kind,
            @Schema(description = "资源键或编码") String key,
            @Schema(description = "资源名称") String name,
            @Schema(description = "当前发布版本，尚未发布时为零") int version,
            @Schema(description = "是否存在尚未发布的修改") boolean changed,
            @Schema(description = "是否为基础资料") boolean master,
            @Schema(description = "带类型前缀的直接依赖键") List<String> dependencies,
            @Schema(description = "实体标识到物理表名的映射") Map<String, String> tables,
            @Schema(description = "实体标识到实体名称的映射") Map<String, String> entityNames,
            @Schema(description = "依赖位置和变更说明") List<String> details) {
    }

    @Schema(description = "可替换的已发布基础资料")
    public record Replacement(
            @Schema(description = "资源键或编码") String key,
            @Schema(description = "基础资料名称") String name) {
    }

    @Schema(description = "可选发布资源及可供替换的基础资料")
    public record Catalog(
            @Schema(description = "可选择的成员") List<Resource> items,
            @Schema(description = "可以选择的替换资料") List<Replacement> replacements) {
    }

    public ApplicationReleaseVO next(Status state, List<String> errors, List<Step> entries, String result) {
        return new ApplicationReleaseVO(id, version + 1, mode, application, target, name, state, items, errors, entries, result);
    }
}
