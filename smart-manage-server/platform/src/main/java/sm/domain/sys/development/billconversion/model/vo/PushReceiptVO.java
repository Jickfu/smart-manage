package sm.domain.sys.development.billconversion.model.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "正式下推回执")
public record PushReceiptVO(
        @Schema(description = "目标对象键") String objectKey,
        @Schema(description = "目标单据名称") String name,
        @Schema(description = "生成的目标单ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long id,
        @Schema(description = "目标单号") String number,
        @Schema(description = "当前能否编辑") boolean editable,
        @Schema(description = "是否为重复请求返回的原回执") boolean replayed) {

}
