package sm.domain.sys.development.billconversion.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;

@Schema(description = "核对后的转换规则与本环境的对象快照，未保存")
public record ConversionFileVO(
        @Schema(description = "规则编码") String number,
        @Schema(description = "规则名称") String name,
        @Schema(description = "确认可移植的规则正文") ConversionRuleForm rule,
        @Schema(description = "本地源单据定义") BillDescriptor source,
        @Schema(description = "本地目标单据定义") BillDescriptor target) {
}
