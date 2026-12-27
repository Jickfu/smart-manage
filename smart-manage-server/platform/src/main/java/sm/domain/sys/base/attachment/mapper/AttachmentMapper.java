package sm.domain.sys.base.attachment.mapper;

import java.time.LocalDateTime;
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

    /** 仅加载清理所需的定位和诊断字段，是否仍可删除由事务内加锁后复核。 */
    @Select("""
            <script>
            SELECT id, storage_type, object_key FROM t_sys_attachment
            WHERE (status = 'PENDING_DELETE' OR (status = 'TEMP' AND expires_at &lt; #{cutoff}))
            <if test="afterId != null">AND id &gt; #{afterId}</if>
            ORDER BY id LIMIT #{batchSize}
            </script>
            """)
    List<AttachmentEntity> selectCleanupBatch(@Param("cutoff") LocalDateTime cutoff, @Param("afterId") Long afterId, @Param("batchSize") int batchSize);
}
