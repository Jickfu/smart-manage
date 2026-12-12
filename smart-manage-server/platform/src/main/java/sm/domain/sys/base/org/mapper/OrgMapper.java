package sm.domain.sys.base.org.mapper;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.org.model.entity.OrgEntity;

/**
 * @author Chekfu
 */
@Mapper
public interface OrgMapper extends BaseMapper<OrgEntity> {
    /** 行政组织只有一棵树。跨实例共用事务级互斥锁，避免扫描后代期间插入或移入新节点。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('smart-manage:t_sys_org:tree', 0))")
    int lockTreeStructure();

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            <script>
            SELECT * FROM t_sys_org WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR UPDATE
            </script>
            """)
    List<OrgEntity> selectForUpdate(@Param("ids") Collection<Long> ids);

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            <script>
            SELECT id FROM t_sys_org WHERE enabled AND NOT archived AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR SHARE
            </script>
            """)
    List<Long> lockAvailableIds(@Param("ids") Collection<Long> ids);
}
