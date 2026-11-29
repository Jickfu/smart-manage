package sm.domain.sys.message.email.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

import sm.domain.sys.message.email.model.entity.EmailAccountEntity;

@Mapper
public interface EmailAccountMapper extends BaseMapper<EmailAccountEntity> {
}
