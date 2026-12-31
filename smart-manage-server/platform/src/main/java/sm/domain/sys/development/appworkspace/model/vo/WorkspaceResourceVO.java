package sm.domain.sys.development.appworkspace.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用开发资源摘要")
public record WorkspaceResourceVO(
        @Schema(description = "所属领域与应用编码") String application,
        @Schema(description = "资源类型") String kind,
        @Schema(description = "本地记录标识，代码对象为 CODE: 加对象键") String resourceId,
        @Schema(description = "资源编码或对象键") String number,
        @Schema(description = "资源名称") String name,
        @Schema(description = "开发分组标识，空时未分组") Long groupId,
        @Schema(description = "草稿、已有发布、有未发布修改或代码定义") String status,
        @Schema(description = "当前发布版本或代码声明版本") String publishedVersion,
        @Schema(description = "修改时间") LocalDateTime updateTime,
        @Schema(description = "转换的源对象键") String sourceKey,
        @Schema(description = "转换的目标对象键") String targetKey,
        @Schema(description = "绑定的源对象版本") Integer sourceVersion,
        @Schema(description = "绑定的目标对象版本") Integer targetVersion,
        @Schema(description = "流程适用的业务标识") String businessType,
        @Schema(description = "在关联查询中描述关系方向及版本") String relation,
        @Schema(description = "业务对象种类，单据或基础资料，其余资源为空") String objectKind) {
    public WorkspaceResourceVO related(String label) {
        return new WorkspaceResourceVO(application, kind, resourceId, number, name, groupId, status, publishedVersion, updateTime, sourceKey, targetKey, sourceVersion, targetVersion, businessType, label, objectKind);
    }
}
