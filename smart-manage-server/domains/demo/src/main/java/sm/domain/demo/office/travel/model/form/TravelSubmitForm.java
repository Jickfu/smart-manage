package sm.domain.demo.office.travel.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "出差申请提交和发起审批")
public class TravelSubmitForm extends TravelSaveForm {
    @Schema(description = "用于重放判断的提交请求 UUID")
    @NotNull
    private java.util.UUID requestId;
}
