package sm.domain.sys.message.email.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

import sm.domain.sys.message.email.model.entity.EmailAttemptEntity;

@Mapper
public interface EmailAttemptMapper extends BaseMapper<EmailAttemptEntity> {
}
