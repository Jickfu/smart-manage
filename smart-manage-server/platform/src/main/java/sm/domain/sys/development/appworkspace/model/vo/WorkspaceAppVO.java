package sm.domain.sys.development.appworkspace.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "可用于设计业务对象的应用")
public record WorkspaceAppVO(
        @Schema(description = "领域编码") String domain,
        @Schema(description = "领域名称") String domainName,
        @Schema(description = "应用编码") String app,
        @Schema(description = "应用名称") String appName,
        @Schema(description = "ID") Long id,
        @Schema(description = "领域标识") Long domainId,
        @Schema(description = "是否由开发平台管理") boolean managed,
        @Schema(description = "应用当前是否启用") boolean enabled,
        @Schema(description = "受管应用是否已首次上线") boolean launched,
        @Schema(description = "应用目录修订号") Integer version) {
}
