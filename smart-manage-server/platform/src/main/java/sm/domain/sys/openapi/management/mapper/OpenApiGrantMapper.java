package sm.domain.sys.openapi.management.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.openapi.management.model.entity.OpenApiGrantEntity;
import sm.domain.sys.openapi.management.model.vo.OpenApiGrantedApplicationVO;

@Mapper
public interface OpenApiGrantMapper extends BaseMapper<OpenApiGrantEntity> {
    /** 下线也会影响当前停用应用的既有授权，管理员需要看到完整清单。 */
    @Select("""
            SELECT app.id, app.number, app.name, app.enabled
            FROM t_sys_openapi_grant grant_row
            JOIN t_sys_openapi_application app ON app.id = grant_row.application_id
            WHERE grant_row.operation_key = #{operationKey}
            ORDER BY app.number
            """)
    List<OpenApiGrantedApplicationVO> selectApplications(@Param("operationKey") String operationKey);
}
