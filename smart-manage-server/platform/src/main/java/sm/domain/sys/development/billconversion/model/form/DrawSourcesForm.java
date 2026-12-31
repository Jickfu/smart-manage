package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "按已发布规则查询当前组织可见的源单摘要")
public class DrawSourcesForm extends PageForm {
    @Schema(description = "目标单据对象键")
    private String targetKey;
    @Schema(description = "预期组织ID")
    private long expectedOrgId;
    @Schema(description = "转换规则ID")
    private long ruleId;
    @Schema(description = "选单时的规则发布版本")
    private int publishedVersion;
    @Schema(description = "完整源单编号，缺省时不限编号")
    private String number;
}
