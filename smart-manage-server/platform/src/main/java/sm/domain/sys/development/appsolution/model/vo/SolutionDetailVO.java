package sm.domain.sys.development.appsolution.model.vo;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.appsolution.model.form.SolutionFlowForm;

@Schema(description = "应用方案详情")
public record SolutionDetailVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "草稿并发版本") Integer version,
        @Schema(description = "不可变方案编码") String number,
        @Schema(description = "方案名称") String name,
        @Schema(description = "领域与应用编码，以点分隔") String application,
        @Schema(description = "最新发布版本号，未发布时为空") String latest,
        @Schema(description = "最后修改时间") LocalDateTime updateTime,
        @Schema(description = "单据及业务基础资料的对象键") List<String> bills,
        @Schema(description = "转换规则编码") List<String> rules,
        @Schema(description = "选入方案的流程及其来源发布版本") List<SolutionFlowForm> flows,
        @Schema(description = "历史制品") List<SolutionReleaseVO> releases,
        @Schema(description = "可随版本携带的应用目录") SolutionDirectoryVO directory,
        @Schema(description = "选入方案的报表键") List<String> reports,
        @Schema(description = "打印模板键") List<String> prints,
        @Schema(description = "上次发布的来源版本，以成员类型加冒号和业务键索引，含随目录交付的首页") Map<String, Integer> previousVersions) {
}
