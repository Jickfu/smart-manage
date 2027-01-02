package sm.domain.sys.development.billconversion.contract;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** 报表只提交已经过源单授权的行。转换模块按发布规则解析本地身份并复核原计量绑定，避免报表自行拼接关联表。 */
public interface ConversionStatistics {
    /** 在单独换版事务中，统计使用方核对已发布报表，避免留下无法解释的业务进度。 */
    interface Publication {
        void verify(String sourceKey, String ruleNumber);
    }

    /** 规则编码可跨环境交付，规则 ID 仅用于定位当前环境中的规则，不进入报表定义。 */
    record Binding(long ruleId, String number, String sourceKey, String entryId, String quantityFieldId, String targetKey) {
    }

    record Source(long billId, long rowId) {
    }

    /** 已释放的分配保留原值。下游不完整可见或历史计量不明时拒绝整次查询，禁止用零补齐。 */
    record Allocation(Source source, long allocationId, Long targetId, String targetNumber, BigDecimal original, BigDecimal occupied, BigDecimal effective, String releaseReason) {
    }

    /** 选择来源与计量分录时列出适用的已发布规则。同一规则每个计量分录一项。 */
    List<Binding> bindings(String sourceKey);

    /** 以规则和指定源行集合批量读取，不逐行查询目标单。仅在当前事务内使用。 */
    List<Allocation> allocations(Binding binding, Set<Source> sources);
}
