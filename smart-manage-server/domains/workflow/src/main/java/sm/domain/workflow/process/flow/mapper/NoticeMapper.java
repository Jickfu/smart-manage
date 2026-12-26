package sm.domain.workflow.process.flow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

import sm.domain.workflow.process.flow.model.entity.NoticeEntity;

@Mapper
public interface NoticeMapper extends BaseMapper<NoticeEntity> {
}
