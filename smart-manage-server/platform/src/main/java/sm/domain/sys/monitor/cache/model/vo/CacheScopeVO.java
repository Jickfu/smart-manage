package sm.domain.sys.monitor.cache.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 受控应用缓存与基础设施目录节点。
 */
@Schema(description = "缓存范围输出模型")
@Data
@Builder
public class CacheScopeVO {
    @Schema(description = "缓存目录节点类型：APPLICATION、CACHE、INFRASTRUCTURE")
    private String type;
    @Schema(description = "名称")
    private String name;
    @Schema(description = "受控缓存资源标识")
    private String resourceKey;
    @Schema(description = "缓存或基础设施资源的用途，仅叶节点提供")
    private String description;
    @Schema(description = "应用缓存配置的有效期，单位秒，仅 CACHE 节点提供")
    private Integer expireSeconds;
    @Schema(description = "该资源是否允许预览值，仅叶节点提供，实际访问仍需预览权限")
    private Boolean valueReadable;
    @Schema(description = "叶节点查询方式，USER_ID 用户 ID、CATEGORY_NUMBER 分类编码、FIXED 固定键、INDEX 实例索引、CATEGORY_ONLY 仅类别")
    private String lookupType;
    @Schema(description = "子节点列表")
    private List<CacheScopeVO> children;
}
