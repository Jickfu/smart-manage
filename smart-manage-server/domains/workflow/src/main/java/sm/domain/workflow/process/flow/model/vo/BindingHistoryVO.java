package sm.domain.workflow.process.flow.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "流程方案变更记录")
public class BindingHistoryVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "变更后的方案版本号，从零开始")
    private Integer revision;
    @Schema(description = "操作类型，CREATE 新建，EDIT 修改，ENABLE 启用，DISABLE 停用")
    private String operation;
    @Schema(description = "操作人标识")
    private Long actorId;
    @Schema(description = "操作人姓名，用户不存在时为空")
    private String actorName;
    @Schema(description = "变更时间")
    private LocalDateTime changeTime;
    @Schema(description = "上一次修订，新建或上次修订不在可见组织范围内时为空")
    private Snapshot before;
    @Schema(description = "本次修订")
    private Snapshot after;

    @Data
    @Schema(description = "流程方案修订快照")
    public static class Snapshot {
        @Schema(description = "方案名称")
        private String name;
        @Schema(description = "发布版本所属的流程定义标识")
        private Long definitionId;
        @Schema(description = "不可变发布版本标识")
        private Long releaseId;
        @Schema(description = "来源业务标识")
        private String businessType;
        @Schema(description = "发布时的流程名称")
        private String definitionName;
        @Schema(description = "发布版本号")
        private Integer publishedVersion;
        @Schema(description = "适用组织标识，空表示全部组织")
        private Long orgId;
        @Schema(description = "方案保存时的组织名称")
        private String orgName;
        @Schema(description = "是否包含下级组织")
        private Boolean includeChildren;
        @Schema(description = "匹配优先级，数值越大优先级越高")
        private Integer priority;
        @Schema(description = "启动条件树 JSON，空表示不限制")
        private String condition;
        @Schema(description = "是否启用")
        private Boolean enabled;
    }
}
