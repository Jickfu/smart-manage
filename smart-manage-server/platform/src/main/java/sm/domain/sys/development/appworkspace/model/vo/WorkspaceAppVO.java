package sm.domain.sys.development.appworkspace.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "可用于设计业务对象的应用")
public record WorkspaceAppVO(
        @Schema(description = "领域编码") String domain,
        @Schema(description = "领域名称") String domainName,
        @Schema(description = "应用编码") String app,
        @Schema(description = "应用名称") String appName) {
}
