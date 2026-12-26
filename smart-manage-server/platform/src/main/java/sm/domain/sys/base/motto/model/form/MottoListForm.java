package sm.domain.sys.base.motto.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Schema(description = "箴言列表输入表单")
@Data
@EqualsAndHashCode(callSuper = true)
public class MottoListForm extends PageForm {
    @Schema(description = "正文关键词")
    private String keyword;
}
