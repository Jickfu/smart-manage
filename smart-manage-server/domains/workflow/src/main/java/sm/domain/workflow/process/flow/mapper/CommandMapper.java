package sm.domain.workflow.process.flow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.workflow.process.flow.model.entity.CommandEntity;

@Mapper
public interface CommandMapper extends BaseMapper<CommandEntity> {
    /** 撤回需在来源单据锁之前串行化同一请求，避免重试读到已退回的原单。 */
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(#{requestId}, #{actorId}))")
    Integer lockWithdrawal(@Param("requestId") String requestId, @Param("actorId") Long actorId);
}
