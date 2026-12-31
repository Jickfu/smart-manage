package sm.domain.sys.development.billdesign.contract;

import java.util.Map;
import java.util.Set;

/** 代码引用提供方按需支持导入。只返回当前可选择、编码完全匹配且结果唯一的记录，保存时仍须复核过滤。 */
public interface CodeReferenceNumbers {
    Map<String, Long> resolveNumbers(BillObjectRef ref, Set<String> numbers);
}
