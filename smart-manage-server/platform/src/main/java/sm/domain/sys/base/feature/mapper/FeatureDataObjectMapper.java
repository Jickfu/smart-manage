package sm.domain.sys.base.feature.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.feature.model.vo.FeatureDataObjectVO;

@Mapper
public interface FeatureDataObjectMapper {
    List<FeatureDataObjectVO> selectByFeatureId(@Param("featureId") Long featureId);
}
