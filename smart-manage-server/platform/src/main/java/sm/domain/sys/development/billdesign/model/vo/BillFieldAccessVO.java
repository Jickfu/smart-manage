package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "已发布对象的本地字段授权")
public record BillFieldAccessVO(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "当前发布版本") int publishedVersion,
        @Schema(description = "字段授权版本") int version,
        @Schema(description = "可用角色") List<Role> roles,
        @Schema(description = "本地字段权限") List<Field> fields) {

    @Schema(description = "字段授权角色")
    public record Role(
            @Schema(description = "ID") Long id,
            @Schema(description = "名称") String name,
            @Schema(description = "编码") String number) {
    }

    @Schema(description = "字段及授权明细")
    public record Field(
            @Schema(description = "字段稳定标识") String fieldId,
            @Schema(description = "所属实体名称") String entityName,
            @Schema(description = "字段业务键") String key,
            @Schema(description = "字段名称") String name,
            @Schema(description = "是否纳入管控") boolean managed,
            @Schema(description = "只读角色ID") List<Long> readers,
            @Schema(description = "允许写入的角色ID") List<Long> writers) {
    }
}
