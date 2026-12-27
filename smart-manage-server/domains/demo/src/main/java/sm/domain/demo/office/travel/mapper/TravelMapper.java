package sm.domain.demo.office.travel.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.demo.office.common.model.vo.OfficeApplicationSummaryVO;
import sm.domain.demo.office.travel.model.entity.TravelEntity;

@Mapper
public interface TravelMapper extends BaseMapper<TravelEntity> {
    // 条件只由服务端的数据范围构造，两个状态在同一快照内统计。
    @Select("""
            SELECT count(*) FILTER (WHERE bill_status = 'A') AS saved,
                   count(*) FILTER (WHERE bill_status = 'B') AS submitted
            FROM t_demo_travel ${ew.customSqlSegment}
            """)
    OfficeApplicationSummaryVO selectHomeSummary(@Param(Constants.WRAPPER) LambdaQueryWrapper<TravelEntity> scope);

    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(#{requestId}, 731905))")
    Integer lockSubmission(@Param("requestId") String requestId);
}
