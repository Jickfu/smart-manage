package sm.domain.sys.base.org.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.base.org.contract.OrgReferenceCount;

@Schema(description = "组织变更影响，仅供确认，执行时重新校验")
public record OrgImpactVO(@Schema(description = "操作目标及路径") List<Item> items,
        @Schema(description = "是否改变组织结构、编码或名称") boolean structureChanged,
        @Schema(description = "未包含在操作目标中的下级组织数量") int descendantCount,
        @Schema(description = "主职人数") int primaryUserCount,
        @Schema(description = "启用账号的主职人数") int enabledPrimaryUserCount,
        @Schema(description = "兼职人数") int secondaryUserCount,
        @Schema(description = "业务引用统计") List<OrgReferenceCount> references,
        @Schema(description = "无法执行操作的原因") List<String> blockers) {
    @Schema(description = "组织变更前后路径")
    public record Item(@Schema(description = "ID") Long id,
            @Schema(description = "原长名称") String namePath,
            @Schema(description = "原长编码") String numberPath,
            @Schema(description = "目标长名称") String targetNamePath,
            @Schema(description = "目标长编码") String targetNumberPath,
            @Schema(description = "变更上级时用于保存核对的目标上级版本号") Integer targetParentVersion) {
    }
}
