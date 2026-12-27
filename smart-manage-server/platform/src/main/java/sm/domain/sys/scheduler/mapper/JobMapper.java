package sm.domain.sys.scheduler.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.scheduler.model.entity.JobEntity;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.form.JobListForm;
import sm.domain.sys.scheduler.model.vo.JobExecutionSnapshotVO;
import sm.domain.sys.scheduler.model.vo.JobListVO;
import sm.domain.sys.scheduler.model.vo.JobRuntimeVO;
import sm.domain.sys.scheduler.model.vo.SchedulerCatalogRowVO;
import sm.system.query.ListSqlQuery;

/**
 * @author Chekfu
 */
@Mapper
public interface JobMapper extends BaseMapper<JobEntity> {
    record JobCounts(long total, long enabled) {
    }

    // 任务总数和启用数取同一快照，避免并发新增或启停导致首页的暂停数与实际状态矛盾。
    @Select("SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE status = 'ENABLED') AS enabled FROM t_sys_job")
    JobCounts selectJobCounts();

    Page<JobListVO> selectListPage(Page<JobListVO> page, @Param("form") JobListForm form,
            @Param("listQuery") ListSqlQuery listQuery);

    @Select("SELECT id FROM t_sys_job ORDER BY id")
    List<Long> selectDefinitionIds();

    List<SchedulerCatalogRowVO> selectCatalog();

    @Select("SELECT start_time, status FROM t_sys_job_runtime WHERE job_id = #{jobId}")
    JobRuntimeVO selectRuntime(@Param("jobId") Long jobId);

    @Select("SELECT * FROM t_sys_job WHERE id = #{id} FOR UPDATE")
    JobEntity selectForDelete(@Param("id") Long id);

    @Delete("DELETE FROM t_sys_job_runtime WHERE job_id = #{jobId}")
    int deleteRuntime(@Param("jobId") Long jobId);

    int startRuntime(JobLogEntity execution);

    int finishRuntime(@Param("jobId") Long jobId, @Param("executionId") Long executionId,
            @Param("startTime") LocalDateTime startTime, @Param("result") JobLogEntity result);

    JobExecutionSnapshotVO selectExecutionSnapshot(@Param("id") Long id);
}
