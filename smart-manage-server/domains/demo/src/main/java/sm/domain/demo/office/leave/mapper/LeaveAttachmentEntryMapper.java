package sm.domain.demo.office.leave.mapper;

import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.demo.office.leave.model.entity.LeaveAttachmentEntryEntity;

@Mapper
public interface LeaveAttachmentEntryMapper extends BaseMapper<LeaveAttachmentEntryEntity> {
    @Select("SELECT attachment_id FROM t_demo_leave_attachment_entry WHERE parent_id = #{parentId}")
    Set<Long> selectAttachmentIds(@Param("parentId") Long parentId);
}
