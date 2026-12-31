package sm.domain.sys.development.billdesign.contract;

import java.util.Map;
import java.util.Set;

/** 只查询可用应用中已发布的设计单据版本，不授予业务数据访问权。 */
@FunctionalInterface
public interface BillReleaseCatalog {
    Map<String, Integer> currentVersions(Set<String> objectKeys);

    /** 仅供流程设计侧解析同应用的转换目标，不作为执行授权。 */
    default Map<String, Integer> designVersions(Set<String> objectKeys) {
        return currentVersions(objectKeys);
    }
}
