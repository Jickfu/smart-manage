package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用方案候选资源")
public record SolutionMemberVO(
        @Schema(description = "对象键、报表键或规则编码") String key,
        @Schema(description = "当前发布名称") String name,
        @Schema(description = "已发布版本") int version,
        @Schema(description = "规则或报表的源对象键") String source,
        @Schema(description = "规则的目标对象键") String target,
        @Schema(description = "是否包含未发布修改") boolean changed,
        @Schema(description = "设计对象种类 BILL 单据或 MASTER_DATA 基础资料") String objectKind,
        @Schema(description = "直接引用的已发布对象键，包含分组来源") List<String> references,
        @Schema(description = "规则或报表依赖的包外代码单据") String codeKey,
        @Schema(description = "报表依赖的计量规则编码") List<String> rules,
        @Schema(description = "打印来源类型") String printPurpose,
        @Schema(description = "规则或报表使用的代码单据发布版本") Integer codeVersion,
        @Schema(description = "正式单据是否要求审批流程") boolean workflowEnabled) {
}
