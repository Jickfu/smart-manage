package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import sm.system.form.PageForm;

@Getter
@Setter
@Schema(description = "应用方案分页查询")
public class SolutionPageForm extends PageForm {
    @Schema(description = "方案编码或名称关键字")
    private String keyword;
    @Schema(description = "领域与应用编码，省略时查询全部有权方案")
    private String application;
}
