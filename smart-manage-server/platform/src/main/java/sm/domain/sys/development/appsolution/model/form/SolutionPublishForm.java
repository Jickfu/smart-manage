package sm.domain.sys.development.appsolution.model.form;

import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "发布应用方案")
public record SolutionPublishForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "草稿并发版本") Integer version,
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release,
        @Schema(description = "版本说明") String description,
        @Schema(description = "已确认的来源发布版本，含流程、报表或目录时按类型:编码索引。首页随目录摘要确认") Map<String, Integer> versions,
        @Schema(description = "确认携带当前应用目录时提交的目录摘要") String directoryDigest) {
    public SolutionPublishForm(Long id, Integer version, String release, String description, Map<String, Integer> versions) {
        this(id, version, release, description, versions, null);
    }
}
