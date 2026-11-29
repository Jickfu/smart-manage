package sm.domain.sys.monitor.script.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

import sm.domain.sys.monitor.script.model.entity.ScriptEntity;

@Mapper
public interface ScriptMapper extends BaseMapper<ScriptEntity> {
}
