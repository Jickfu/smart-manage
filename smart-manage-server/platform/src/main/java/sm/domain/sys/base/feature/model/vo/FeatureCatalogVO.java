package sm.domain.sys.base.feature.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "功能管理的领域与应用目录，空领域不返回应用信息")
@Data
public class FeatureCatalogVO {
    @Schema(description = "领域ID")
    private Long domainId;
    @Schema(description = "领域名称")
    private String domainName;
    @Schema(description = "应用ID，空领域无此值")
    private Long appId;
    @Schema(description = "应用名称，空领域无此值")
    private String appName;
}
