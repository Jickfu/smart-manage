package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用目录发布确认信息")
public record SolutionDirectoryVO(
        @Schema(description = "方案已拥有应用目录") boolean owned,
        @Schema(description = "本次可交付的目录摘要") String digest,
        @Schema(description = "应用名称") String name,
        @Schema(description = "按菜单编码排列的目录") List<Entry> menus,
        @Schema(description = "目录暂不能交付的原因") String issue,
        @Schema(description = "随目录交付的首页发布版，空表示未发布首页") Integer homeVersion,
        @Schema(description = "首页依赖的报表键") List<String> homeReports) {
    @Schema(description = "目录入口")
    public record Entry(
            @Schema(description = "入口名称") String name,
            @Schema(description = "入口编码") String number,
            @Schema(description = "父分组编码") String parent,
            @Schema(description = "发布对象键，分组为空") String objectKey,
            @Schema(description = "入口权限编码") String permission,
            @Schema(description = "启用") boolean enabled) {
    }
}
