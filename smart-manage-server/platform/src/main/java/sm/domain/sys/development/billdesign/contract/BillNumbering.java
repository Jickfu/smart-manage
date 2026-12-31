package sm.domain.sys.development.billdesign.contract;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.base.numberrule.contract.NumberPublication.Segment;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "自动编号设置，未配置时单据使用系统标识，基础资料使用手工编码")
public record BillNumbering(
        @Schema(description = "规则来源，MANAGED 随方案或 LOCAL 目标环境绑定") String source,
        @Schema(description = "流水作用域，按组织 ORG 或全局 GLOBAL") String scopeType,
        @Schema(description = "流水重置周期") String resetPeriod,
        @Schema(description = "新分段起始值") Integer startValue,
        @Schema(description = "随方案交付的格式段") List<Segment> segments) {
}
