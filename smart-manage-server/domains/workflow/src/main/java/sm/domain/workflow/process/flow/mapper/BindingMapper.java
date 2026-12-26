package sm.domain.workflow.process.flow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.vo.BindingHistoryVO;

@Mapper
public interface BindingMapper extends BaseMapper<BindingEntity> {
    int appendHistory(@Param("id") Long id, @Param("bindingId") Long bindingId, @Param("revision") Integer revision,
            @Param("operation") String operation, @Param("actorId") Long actorId);

    Page<BindingHistoryVO> selectHistoryPage(Page<BindingHistoryVO> page, @Param("bindingId") Long bindingId,
            @Param("administrator") boolean administrator, @Param("orgId") Long orgId);
}
