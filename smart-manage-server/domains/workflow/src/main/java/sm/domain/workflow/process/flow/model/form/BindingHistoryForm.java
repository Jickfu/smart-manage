package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "流程方案变更历史查询")
public class BindingHistoryForm extends PageForm {
    @NotNull(message = "请选择流程方案")
    @Schema(description = "流程方案标识")
    private Long bindingId;
}
