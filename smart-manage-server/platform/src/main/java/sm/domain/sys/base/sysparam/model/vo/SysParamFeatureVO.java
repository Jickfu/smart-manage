package sm.domain.sys.base.sysparam.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 只投影参数管理范围所需的目录路径和功能标识，不返回功能管理详情。 */
@Data
@Schema(description = "系统参数功能归属选项")
public class SysParamFeatureVO {
    @Schema(description = "领域标识")
    private Long domainId;
    @Schema(description = "领域名称")
    private String domainName;
    @Schema(description = "应用标识")
    private Long appId;
    @Schema(description = "应用名称")
    private String appName;
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "稳定功能键")
    private String featureKey;
    @Schema(description = "功能名称")
    private String name;
}
