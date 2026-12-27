package sm.domain.sys.base.feature.contract;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 供业务领域按显式登记的功能键批量定位目录，不提供数据库对象或用户授权信息。 */
public interface FeaturePathReader {
    List<FeaturePath> findVisiblePaths(Set<String> featureKeys);

    /** 仅在读取已授权业务详情时使用其持久化的绑定键，不扩大新建时可选范围。 */
    Optional<FeaturePath> findBoundPath(String featureKey);

    /** 新增业务引用时在写事务内锁定并复核可见性，已有引用不调用。 */
    boolean lockVisibleFeature(String featureKey);
}
