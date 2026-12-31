package sm.domain.sys.base.numberrule.contract;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** 对象发布器和应用安装器共用的编号登记边界。编号引用由功能确定，不接受调用方指定规则键或计数。 */
public interface NumberPublication {
    enum Kind {
        BILL, MASTER_ORG, MASTER_GLOBAL
    }

    record Target(String featureKey, String name, Kind kind, String source, String scopeType, String resetPeriod,
            Integer startValue, List<Segment> segments) {
        public String referenceKey() {
            return featureKey + ".number";
        }

        public boolean managed() {
            return "MANAGED".equals(source);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "自动编号格式段")
    record Segment(
            @Schema(description = "从一开始的连续段序号") Integer sort,
            @Schema(description = "固定文本、日期、业务变量或顺序号") String segmentType,
            @Schema(description = "固定文本或受控变量键") String value,
            @Schema(description = "日期格式") String format,
            @Schema(description = "顺序号补零位数") Integer length,
            @Schema(description = "段后分隔符") String separator) {
    }

    /** 校验规则并返回发布后能否直接取号，未绑定的本地引用须待目标环境完成配置。 */
    boolean preflight(Target installed, Target next);

    /** 只在对象发布事务内登记，不创建独立事务。 */
    void publish(Target installed, Target next, long featureId, long actor);

    boolean ready(Target target);
}
