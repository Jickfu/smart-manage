package sm.domain.sys.development.appworkspace.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "当前组织的应用资料初始化清单")
public record WorkspaceInitializationVO(
        @Schema(description = "当前任职组织ID") Long orgId,
        @Schema(description = "是否已上线") boolean enabled,
        @Schema(description = "按引用顺序排列的业务资料") List<Dataset> datasets) {

    @Schema(description = "待初始化的资料对象")
    public record Dataset(
            @Schema(description = "业务对象键") String objectKey,
            @Schema(description = "资料名称") String name,
            @Schema(description = "已发布版本") int publishedVersion,
            @Schema(description = "是否全局共享") boolean global,
            @Schema(description = "是否已有在当前组织可用的记录") boolean populated,
            @Schema(description = "是否使用自动编号") boolean automatic,
            @Schema(description = "依赖的资料对象键，含外部资料") List<String> dependencies) {
    }
}
