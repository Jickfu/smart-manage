package sm.domain.sys.scheduler.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.scheduler.model.entity.JobEntity;
import sm.domain.sys.scheduler.model.form.JobListForm;
import sm.domain.sys.scheduler.model.vo.JobExecutionSnapshotVO;
import sm.domain.sys.scheduler.model.vo.JobListVO;
import sm.domain.sys.scheduler.model.vo.SchedulerCatalogRowVO;
import sm.system.query.ListSqlQuery;

/**
 * @author Chekfu
 */
@Mapper
public interface JobMapper extends BaseMapper<JobEntity> {
    Page<JobListVO> selectListPage(Page<JobListVO> page, @Param("form") JobListForm form,
            @Param("listQuery") ListSqlQuery listQuery);

    @Select("SELECT id FROM t_sys_job ORDER BY id")
    List<Long> selectDefinitionIds();

    List<SchedulerCatalogRowVO> selectCatalog();

    JobExecutionSnapshotVO selectExecutionSnapshot(@Param("id") Long id);
}
