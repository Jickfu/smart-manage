package sm.domain.sys.base.numberrule.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.numberrule.model.entity.NumberReferenceEntity;

@Mapper
public interface NumberReferenceMapper extends BaseMapper<NumberReferenceEntity> {
    record Design(String featureKey, String designKind) {
    }

    @Select("""
            SELECT feature.feature_key, ref.design_kind FROM t_sys_number_reference ref
            JOIN t_sys_feature feature ON feature.id=ref.feature_id
            WHERE ref.reference_key=#{key} AND ref.design_kind IS NOT NULL
            """)
    Design selectDesign(@Param("key") String referenceKey);
}
