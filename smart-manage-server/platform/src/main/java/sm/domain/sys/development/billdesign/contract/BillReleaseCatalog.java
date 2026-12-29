package sm.domain.sys.development.billdesign.contract;

import java.util.Map;
import java.util.Set;

/** 只查询可用应用中已发布的设计单据版本，不授予业务数据访问权。 */
@FunctionalInterface
public interface BillReleaseCatalog {
    Map<String, Integer> currentVersions(Set<String> objectKeys);
}
