package sm.domain.sys.base.user.mapper;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.user.model.entity.UserRoleEntity;

@Mapper
public interface UserRoleMapper extends BaseMapper<UserRoleEntity> {
    List<Long> selectExistingRoleIds(@Param("roleIds") Collection<Long> roleIds);

    @Insert("""
            <script>
            INSERT INTO t_sys_user_role (id, user_id, org_id, role_id, create_time, create_user) VALUES
            <foreach collection="relations" item="relation" separator=",">
                (#{relation.id}, #{relation.userId}, #{relation.orgId}, #{relation.roleId}, #{relation.createTime}, #{relation.createUser})
            </foreach>
            </script>
            """)
    int insertRelations(@Param("relations") List<UserRoleEntity> relations);
}
