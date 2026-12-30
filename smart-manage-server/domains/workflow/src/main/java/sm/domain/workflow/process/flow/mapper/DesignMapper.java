package sm.domain.workflow.process.flow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

import sm.domain.workflow.process.flow.model.entity.DesignEntity;

@Mapper
public interface DesignMapper extends BaseMapper<DesignEntity> {
    // 首次保存没有可锁的定义行。等待后清理会话一级缓存，持锁复算必须读取最新现场。
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('workflow-design:' || #{code}, 0))")
    int lockCode(String code);
}
