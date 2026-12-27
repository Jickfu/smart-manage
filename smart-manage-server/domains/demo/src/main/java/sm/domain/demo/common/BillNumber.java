package sm.domain.demo.common;

import java.util.function.Predicate;

import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 单据切换规则或重置周期后，新计数器可能遇到同一组织已使用的历史号码。 */
public final class BillNumber {
    private static final int MAX_ATTEMPTS = 100;

    private BillNumber() {
    }

    /** 由单据按自身唯一键判定占用。插入前避让，避免唯一约束异常使整个 PostgreSQL 事务失效。 */
    public static String nextAvailable(NumberGenerator generator, String referenceKey,
            NumberGenerationContext context, Predicate<String> occupied) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String candidate = generator.nextNumber(referenceKey, context);
            if (!occupied.test(candidate)) {
                return candidate;
            }
        }
        throw new BizException(ResultEnum.DATA_CONFLICT, "连续 " + MAX_ATTEMPTS + " 个单号已被占用，请检查编号规则、重置周期或新分段的起始流水");
    }
}
