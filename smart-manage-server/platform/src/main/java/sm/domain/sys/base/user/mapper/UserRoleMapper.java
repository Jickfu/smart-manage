package sm.domain.sys.base.user.mapper;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.user.model.entity.UserRoleEntity;

@Mapper
public interface UserRoleMapper extends BaseMapper<UserRoleEntity> {
    List<Long> selectExistingRoleIds(@Param("roleIds") Collection<Long> roleIds);
}
