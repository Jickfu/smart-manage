package sm.domain.demo.office.leave.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

import sm.domain.demo.office.leave.model.entity.LeaveAttachmentEntryEntity;

@Mapper
public interface LeaveAttachmentEntryMapper extends BaseMapper<LeaveAttachmentEntryEntity> {
}
