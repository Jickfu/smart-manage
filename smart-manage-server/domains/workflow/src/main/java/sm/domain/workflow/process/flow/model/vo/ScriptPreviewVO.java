package sm.domain.workflow.process.flow.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "脚本试算结果")
public class ScriptPreviewVO {
    @Schema(description = "运算返回值，未触发业务动作")
    private String result;
}
