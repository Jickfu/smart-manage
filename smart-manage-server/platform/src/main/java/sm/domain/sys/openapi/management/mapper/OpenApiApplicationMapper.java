package sm.domain.sys.openapi.management.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.openapi.management.model.entity.OpenApiApplicationEntity;

@Mapper
public interface OpenApiApplicationMapper extends BaseMapper<OpenApiApplicationEntity> {
    /** 应用配置和凭据状态变更按应用串行，防止凭据对应的算法过期。 */
    @Select("SELECT * FROM t_sys_openapi_application WHERE id = #{id} FOR UPDATE")
    OpenApiApplicationEntity selectForUpdate(@Param("id") Long id);
}
