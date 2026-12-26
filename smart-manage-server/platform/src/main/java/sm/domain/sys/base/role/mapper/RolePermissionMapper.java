package sm.domain.sys.base.role.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.role.model.entity.RolePermissionEntity;
import sm.domain.sys.base.role.model.vo.RoleMenuDependencyVO;

@Mapper
public interface RolePermissionMapper extends BaseMapper<RolePermissionEntity> {
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT permission_id FROM t_sys_role_perms WHERE role_id = #{roleId} ORDER BY permission_id")
    List<Long> selectPermissionIds(@Param("roleId") Long roleId);

    /** 每条存在的权限返回一个标记，按 ID 顺序共享锁定至分配事务结束，防止校验后又被删除。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            <script>
            SELECT administrator_only FROM t_sys_permission
            WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR SHARE
            </script>
            """)
    List<Boolean> selectAdministratorFlagsForShare(@Param("ids") List<Long> ids);

    /** 只返回已启用页面的父分组权限，根页面和自带独立入口的页面不要求联选。 */
    @Select("""
            SELECT DISTINCT a.permission_id, b.permission_id AS group_permission_id
            FROM t_sys_menu a
            JOIN t_sys_menu b ON b.id = a.parent_id AND b.app_id = a.app_id
            WHERE a.enabled AND b.enabled AND a.level = 1 AND b.level = 0
              AND a.permission_id IS NOT NULL AND b.permission_id IS NOT NULL
              AND NOT EXISTS (
                SELECT 1 FROM t_sys_menu c WHERE c.enabled AND c.permission_id = a.permission_id
                  AND c.level = 1 AND (c.parent_id IS NULL OR c.parent_id = 0)
              )
            ORDER BY a.permission_id, b.permission_id
            """)
    List<RoleMenuDependencyVO> selectMenuDependencies();

    @Insert("""
            <script>
            INSERT INTO t_sys_role_perms (id, role_id, permission_id, create_time, create_user) VALUES
            <foreach collection="relations" item="relation" separator=",">
                (#{relation.id}, #{relation.roleId}, #{relation.permissionId}, #{relation.createTime}, #{relation.createUser})
            </foreach>
            </script>
            """)
    int insertRelations(@Param("relations") List<RolePermissionEntity> relations);
}
