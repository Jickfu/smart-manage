package sm.domain.sys.base.feature.service;

import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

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
        return featureKeys.isEmpty() ? List.of() : mapper.selectVisiblePaths(featureKeys);
    }

    public FeatureEntity require(Long id) {
        FeatureEntity entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "功能不存在");
        }
        return entity;
    }

    public List<FeatureEntity> findAll() {
        return mapper.selectList(null);
    }
}
