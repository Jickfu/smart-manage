package sm.domain.demo.office.travel.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.demo.office.travel.model.entity.TravelEntity;

@Mapper
public interface TravelMapper extends BaseMapper<TravelEntity> {
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(#{requestId}, 731905))")
    Integer lockSubmission(@Param("requestId") String requestId);
}
