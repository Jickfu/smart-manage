package sm.domain.sys.development.billconversion.model.form;

import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "对一张授权源单执行试算")
public record ConversionSimulationForm(
        @Schema(description = "本次规则") ConversionRuleForm rule,
        @Schema(description = "临时试算项") List<ConversionRuleForm.Probe> probes,
        @Schema(description = "源单ID") long sourceId,
        @Schema(description = "源单数据版本") Integer sourceVersion,
        @Schema(description = "预期组织ID") long expectedOrgId,
        @Schema(description = "本次业务日期") LocalDate businessDate) {

}
