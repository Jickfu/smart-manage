package sm.domain.sys.base.feature.contract;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 供业务领域按显式登记的功能键批量定位目录，不提供数据库对象或用户授权信息。 */
public interface FeaturePathReader {
    List<FeaturePath> findVisiblePaths(Set<String> featureKeys);

    /** 仅用于定位有权访问的既有绑定，包含已隐藏功能，不能作为新增引用的候选目录。 */
    List<FeaturePath> findBoundPaths(Set<String> featureKeys);

    default Optional<FeaturePath> findBoundPath(String featureKey) {
        return findBoundPaths(Set.of(featureKey)).stream().findFirst();
    }

    /** 新增业务引用时在写事务内锁定并复核可见性，已有引用不调用。 */
    boolean lockVisibleFeature(String featureKey);
}
