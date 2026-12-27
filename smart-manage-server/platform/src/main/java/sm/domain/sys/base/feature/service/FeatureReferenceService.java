package sm.domain.sys.base.feature.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.model.entity.FeatureEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 功能目录只读查询。实体引用仅供本领域使用。 */
@Service
@RequiredArgsConstructor
public class FeatureReferenceService implements FeaturePathReader {
    private final FeatureMapper mapper;

    @Override
    public List<FeaturePath> findVisiblePaths(Set<String> featureKeys) {
        return featureKeys.isEmpty() ? List.of() : mapper.selectPaths(featureKeys, true);
    }

    @Override
    public Optional<FeaturePath> findBoundPath(String featureKey) {
        return mapper.selectPaths(Set.of(featureKey), false).stream().findFirst();
    }

    @Override
    public boolean lockVisibleFeature(String featureKey) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("锁定功能可见性需要活动事务");
        }
        return Boolean.TRUE.equals(mapper.selectVisibilityForShare(featureKey));
    }

    public FeatureEntity require(Long id) {
        return requireExisting(mapper.selectById(id));
    }

    /** 菜单保存事务共享锁定功能，防止新引用校验完成后功能被并发隐藏。 */
    public FeatureEntity requireForShare(Long id) {
        return requireExisting(mapper.selectForShare(id));
    }

    private FeatureEntity requireExisting(FeatureEntity entity) {
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "功能不存在");
        }
        return entity;
    }

    public List<FeatureEntity> findAll() {
        return mapper.selectList(null);
    }
}
