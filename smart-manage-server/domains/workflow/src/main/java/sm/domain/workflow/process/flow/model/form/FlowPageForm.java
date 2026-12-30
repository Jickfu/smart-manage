package sm.domain.workflow.process.flow.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "流程查询")
public class FlowPageForm extends PageForm {
    @Schema(description = "业务服务选择或适用方案筛选所用的流程定义 ID")
    private Long definitionId;
    @Schema(description = "编号或名称关键字")
    private String keyword;
    @Schema(description = "个人任务范围，待办、已办或我发起的")
    private String tab;
    @Schema(description = "流程实例标识")
    private Long instanceId;
    @Schema(description = "来源业务标识")
    private String businessType;
    @Schema(description = "目录范围对应的业务标识列表，省略表示不限，空列表表示没有匹配项")
    private List<String> businessTypes;
}
