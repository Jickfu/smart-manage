package sm.domain.sys.development.billconversion.model.vo;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillDocument;

@Schema(description = "单张源单的转换试算结果")
public record SimulationVO(
        @Schema(description = "通过、部分校验、不适用或失败") String status,
        @Schema(description = "配置或数据问题") List<ConversionIssueVO> issues,
        @Schema(description = "尚未覆盖的插件校验") List<String> skipped,
        @Schema(description = "候选字段与临时项的取值依据") List<ConversionTraceVO> traces,
        @Schema(description = "目标业务日期") LocalDate bizDate,
        @Schema(description = "目标单头候选数据") BillDocument.Data head,
        @Schema(description = "按目标业务键分组的候选分录") Map<String, List<BillDocument.Data>> entries) {

}
