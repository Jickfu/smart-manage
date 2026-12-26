package sm.domain.sys.base.feature.contract;

import java.util.List;
import java.util.Set;

/** 供业务领域按显式登记的功能键批量定位目录，不提供数据库对象或用户授权信息。 */
public interface FeaturePathReader {
    List<FeaturePath> findVisiblePaths(Set<String> featureKeys);
}
