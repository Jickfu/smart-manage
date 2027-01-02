package sm.domain.sys.development.billprint.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billprint.contract.PrintTemplate;

@Schema(description = "打印模板及并发、发布版本")
public record PrintDesignVO(@Schema(description = "设计内容") PrintTemplate definition,
        @Schema(description = "当前并发版本") int version,
        @Schema(description = "当前发布版本") int publishedVersion,
        @Schema(description = "是否存在本地修改") boolean changed,
        @Schema(description = "按模板键复核时的正式版，用于草稿比较和恢复") PrintTemplate released) {
    @Schema(description = "运行可用模板")
    public record Choice(@Schema(description = "模板键") String key, @Schema(description = "名称") String name, @Schema(description = "版本") int version,
            @Schema(description = "是否默认") boolean preferred) {
    }
}
