package sm.domain.sys.base.domain.model.form;

import jakarta.validation.constraints.NotBlank;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "领域管理-保存")
public class DomainSaveForm {
    @Schema(description = "ID")
    private Long id;

    @Schema(description = "乐观锁版本号，修改时必传")
    private Integer version;

    @NotBlank(message = "名称不能为空")
    @Schema(description = "名称")
    private String name;

    @NotBlank(message = "编码不能为空")
    @Schema(description = "领域编码，创建后不可修改")
    private String number;

    @Schema(description = "排序")
    private Integer seq;

}
