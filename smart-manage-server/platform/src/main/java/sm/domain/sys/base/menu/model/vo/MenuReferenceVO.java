package sm.domain.sys.base.menu.model.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "菜单编辑候选及已有引用的简要信息")
public class MenuReferenceVO {
    @Schema(description = "ID")
    private Long id;

    @Schema(description = "编码，功能引用使用功能键")
    private String number;

    @Schema(description = "名称")
    private String name;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "稳定功能键，仅功能引用返回，用于匹配页面注册")
    private String featureKey;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "当前发布的单据业务键")
    private String billObjectKey;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "当前发布的单据名称")
    private String billName;
}
