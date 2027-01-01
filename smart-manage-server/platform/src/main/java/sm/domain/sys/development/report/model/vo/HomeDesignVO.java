package sm.domain.sys.development.report.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.report.contract.HomeLayout;

@Schema(description = "首页编排及版本")
public record HomeDesignVO(
        @Schema(description = "当前并发版本") int version,
        @Schema(description = "发布版本，零表示尚未发布") int publishedVersion,
        @Schema(description = "是否有未发布的修改") boolean changed,
        @Schema(description = "设计内容") HomeLayout definition) {
}
