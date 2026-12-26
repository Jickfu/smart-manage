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
    /** 一次读取同一快照中的组织范围，避免改码或移动期间混用新旧层级。 */
    @Select("""
            WITH RECURSIVE subtree AS (
                SELECT id FROM t_sys_org WHERE id = #{orgId}
                UNION ALL
                SELECT child.id FROM t_sys_org child
                JOIN subtree parent ON child.parent_id = parent.id
                WHERE #{includeDescendants}
            )
            SELECT id FROM subtree
            """)
    List<Long> selectScopeIds(@Param("orgId") Long orgId, @Param("includeDescendants") boolean includeDescendants);

    /** 持有结构锁后从新根路径向下重建，按 ID 锁定实际后代，主单审计信息和版本推进覆盖整个子树。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
            WITH RECURSIVE subtree AS (
                SELECT id, number_path::text AS number_path, name_path::text AS name_path
                FROM t_sys_org WHERE id = #{root.id}
                UNION ALL
                SELECT child.id, parent.number_path || '/' || child.number, parent.name_path || '/' || child.name
                FROM t_sys_org child JOIN subtree parent ON child.parent_id = parent.id
            ), locked AS MATERIALIZED (
                SELECT a.id, a.version, b.number_path, b.name_path
                FROM t_sys_org a JOIN subtree b ON b.id = a.id
                WHERE a.id != #{root.id}
                ORDER BY a.id FOR UPDATE OF a
            ), changed AS (
                UPDATE t_sys_org a
                SET number_path = b.number_path, name_path = b.name_path,
                    version = a.version + 1, update_user = #{root.updateUser}, update_time = #{root.updateTime}
                FROM locked b
                WHERE a.id = b.id AND a.version = b.version
                RETURNING a.id
            )
            SELECT (SELECT count(*) FROM changed) = (SELECT count(*) FROM subtree) - 1
            """, affectData = true)
    boolean refreshDescendantPaths(@Param("root") OrgEntity root);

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
