package sm.domain.sys.base.role.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.role.model.entity.RoleDefaultEntity;
import sm.domain.sys.base.role.model.vo.RoleDefaultVO;

/** 默认角色单例配置持久化。 */
@Mapper
public interface RoleDefaultMapper extends BaseMapper<RoleDefaultEntity> {
    RoleDefaultVO selectConfiguration();

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT EXISTS (SELECT 1 FROM t_sys_role_default WHERE id = 1 AND role_id = #{roleId})")
    boolean isDefaultRole(@Param("roleId") Long roleId);

    RoleDefaultEntity selectForUpdate();

    int updateRole(@Param("roleId") Long roleId, @Param("version") Integer version);
}
