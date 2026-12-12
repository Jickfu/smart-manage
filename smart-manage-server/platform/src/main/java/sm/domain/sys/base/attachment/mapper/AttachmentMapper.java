package sm.domain.sys.base.attachment.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;

/**
 * @author Chekfu
 */
@Mapper
public interface AttachmentMapper extends BaseMapper<AttachmentEntity> {
    /** 附件行是确认、删除及备注修改的共同互斥点。 */
    @Select("SELECT * FROM t_sys_attachment WHERE id = #{id} FOR UPDATE")
    AttachmentEntity selectForUpdate(@Param("id") Long id);

    List<AttachmentEntity> selectByBiz(@Param("bizType") String bizType, @Param("bizId") String bizId);
}
