package sm.domain.sys.base.permission.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 权限定义专用目录，一行表示应用级归属或某个具体功能。 */
@Data
@Schema(description = "权限归属候选")
public class PermissionOwnerVO {
    @Schema(description = "领域 ID")
    private Long domainId;
    @Schema(description = "领域名称")
    private String domainName;
    @Schema(description = "应用 ID")
    private Long appId;
    @Schema(description = "应用编码")
    private String appNumber;
    @Schema(description = "应用名称")
    private String appName;
    @Schema(description = "功能 ID，应用级归属为空")
    private Long featureId;
    @Schema(description = "功能键，应用级归属为空")
    private String featureKey;
    @Schema(description = "功能名称，应用级归属为空")
    private String featureName;
}
