package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "可纳入方案的已发布资源")
public record SolutionCatalogVO(
        @Schema(description = "单据及业务基础资料") List<SolutionMemberVO> bills,
        @Schema(description = "规则资源") List<SolutionMemberVO> rules,
        @Schema(description = "审批单据可选的流程发布版本") List<SolutionFlowVO> flows,
        @Schema(description = "报表及其来源单据") List<SolutionMemberVO> reports,
        @Schema(description = "打印模板及其来源") List<SolutionMemberVO> prints,
        @Schema(description = "已由本地发布版或安装方案管理的成员，按资源类型和稳定键区分") List<String> managed) {
}
