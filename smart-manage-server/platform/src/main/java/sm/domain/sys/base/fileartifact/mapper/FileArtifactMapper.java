package sm.domain.sys.base.fileartifact.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.fileartifact.model.entity.FileArtifactEntity;

@Mapper
public interface FileArtifactMapper extends BaseMapper<FileArtifactEntity> {
    /** 三类状态互斥，同批加载版本和下载声明，处理时仍按原版本竞争。 */
    @Select("""
            <script>
            SELECT * FROM t_sys_file_artifact
            WHERE ((status = 'ACTIVE' AND expires_at &lt; #{cutoff})
                   OR (status = 'PENDING_DELETE' AND update_time &lt; #{pendingBefore})
                   OR (status = 'DOWNLOADING' AND download_claimed_at &lt; #{claimedBefore}))
            <if test="afterId != null">AND id &gt; #{afterId}</if>
            ORDER BY id LIMIT #{batchSize}
            </script>
            """)
    List<FileArtifactEntity> selectCleanupBatch(@Param("cutoff") LocalDateTime cutoff, @Param("pendingBefore") LocalDateTime pendingBefore,
            @Param("claimedBefore") LocalDateTime claimedBefore, @Param("afterId") Long afterId, @Param("batchSize") int batchSize);
}
