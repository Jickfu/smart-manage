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
    @Select("SELECT org_id FROM t_sys_org_number_history WHERE number = #{number}")
    Long selectNumberOwner(@Param("number") String number);

    /**
     * 修改路径时一次按 ID 排序锁定当前组织、目标上级和全部后代。老组织可移到新组织下，
     * 先锁根再锁子会与批量启停或任职保存的加锁顺序相反。只读预览使用相同的范围。
     */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            <script>
            WITH RECURSIVE subtree AS (
                SELECT id FROM t_sys_org WHERE id = #{id}
                UNION ALL
                SELECT child.id FROM t_sys_org child JOIN subtree parent ON child.parent_id = parent.id
            )
            SELECT a.* FROM t_sys_org a
            JOIN (SELECT id FROM subtree UNION SELECT CAST(#{parentId} AS bigint)) targets ON a.id = targets.id
            ORDER BY a.id
            <if test="lock">FOR UPDATE OF a</if>
            </script>
            """)
    List<OrgEntity> selectStructure(@Param("id") Long id, @Param("parentId") Long parentId, @Param("lock") boolean lock);

    /** 已封存节点没有未封存后代。逐一排除批内直属下级即可覆盖任意深度的显式封存。 */
    @Select("""
            <script>
            WITH selected AS (
                SELECT id FROM t_sys_org WHERE id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            )
            SELECT EXISTS (
                SELECT 1 FROM t_sys_org a JOIN selected b ON b.id = a.parent_id
                WHERE NOT a.archived AND NOT EXISTS (SELECT 1 FROM selected c WHERE c.id = a.id)
            )
            </script>
            """)
    boolean hasUnselectedChildren(@Param("ids") Collection<Long> ids);

    /** 状态命令只影响勾选项。多选父子时分别排除自身并去重后再展示下级总数。 */
    @Select("""
            <script>
            WITH RECURSIVE subtree AS (
                SELECT id FROM t_sys_org WHERE id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
                UNION
                SELECT child.id FROM t_sys_org child JOIN subtree parent ON child.parent_id = parent.id
            )
            SELECT count(*) FROM subtree
            </script>
            """)
    int countSubtree(@Param("ids") Collection<Long> ids);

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
            SELECT * FROM t_sys_org WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR SHARE
            </script>
            """)
    List<OrgEntity> selectForAssignment(@Param("ids") Collection<Long> ids);
}
