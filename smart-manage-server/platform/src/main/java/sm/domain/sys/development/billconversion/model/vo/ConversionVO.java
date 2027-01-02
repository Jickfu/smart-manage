package sm.domain.sys.development.billconversion.model.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;

@Schema(description = "转换规则摘要和详情")
public record ConversionVO(
        @Schema(description = "ID", type = "string") @JsonFormat(shape = JsonFormat.Shape.STRING) long id,
        @Schema(description = "规则编码") String number,
        @Schema(description = "规则名称") String name,
        @Schema(description = "草稿版本") int version,
        @Schema(description = "当前发布版本，零表示未发布") int publishedVersion,
        @Schema(description = "有未发布修改") boolean changed,
        @Schema(description = "源单业务键") String sourceKey,
        @Schema(description = "目标单业务键") String targetKey,
        @Schema(description = "源单定义版本") int sourceVersion,
        @Schema(description = "目标单定义版本") int targetVersion,
        @Schema(description = "详情返回的规则定义") ConversionRuleForm rule,
        @Schema(description = "保存时的源单结构") BillDescriptor sourceSnapshot,
        @Schema(description = "保存时的目标单结构") BillDescriptor targetSnapshot,
        @Schema(description = "仅详情核对时提供的本地正式规则和对象快照") ConversionFileVO released) {

}
