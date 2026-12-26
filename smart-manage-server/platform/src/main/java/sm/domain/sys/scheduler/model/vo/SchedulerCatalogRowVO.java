package sm.domain.sys.scheduler.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

/**
 * 当前调度目录的行投影，只有执行记录目录关联任务定义。
 */
@Schema(description = "调度目录行输出模型")
@Data
public class SchedulerCatalogRowVO {
    @Schema(description = "所属领域ID")
    private Long domainId;
    @Schema(description = "所属领域名称")
    private String domainName;
    @Schema(description = "所属应用ID")
    private Long appId;
    @Schema(description = "所属应用名称")
    private String appName;
    @Schema(description = "任务ID")
    private Long jobId;
    @Schema(description = "任务名称，同应用下重名时附带编码")
    private String jobTitle;
}
