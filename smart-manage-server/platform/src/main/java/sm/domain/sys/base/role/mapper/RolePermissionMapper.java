package sm.domain.sys.base.role.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.role.model.entity.RolePermissionEntity;

@Mapper
public interface RolePermissionMapper extends BaseMapper<RolePermissionEntity> {
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT permission_id FROM t_sys_role_perms WHERE role_id = #{roleId} ORDER BY permission_id")
    List<Long> selectPermissionIds(@Param("roleId") Long roleId);

    @Select("""
            <script>
            SELECT id FROM t_sys_permission WHERE number IN
            <foreach collection="numbers" item="number" open="(" close=")" separator=",">#{number}</foreach>
            </script>
            """)
    List<Long> selectRestrictedIds(@Param("numbers") Set<String> numbers);
}
