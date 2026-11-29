package sm.domain.sys.scheduler.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.vo.SchedulerCatalogRowVO;

/**
 * @author Chekfu
 */
@Mapper
public interface JobLogMapper extends BaseMapper<JobLogEntity> {

    List<sm.domain.sys.scheduler.model.vo.SchedulerDailyCountVO> selectDailyCounts(
            @Param("start") java.time.LocalDateTime start,
            @Param("end") java.time.LocalDateTime end);

    List<JobLogEntity> selectLatestByJobIds(@Param("jobIds") List<Long> jobIds);

    List<SchedulerCatalogRowVO> selectCatalog();
}
