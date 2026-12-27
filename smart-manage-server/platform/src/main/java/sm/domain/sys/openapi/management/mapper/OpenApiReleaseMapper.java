package sm.domain.sys.openapi.management.mapper;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;

@Mapper
public interface OpenApiReleaseMapper extends BaseMapper<OpenApiReleaseEntity> {
    /** 授权校验及回显只需要操作身份、路由和发布状态，不读取文档及示例。 */
    default List<OpenApiReleaseEntity> selectGrantReleases(Collection<String> operationKeys) {
        if (operationKeys.isEmpty()) {
            return List.of();
        }
        return selectList(new LambdaQueryWrapper<OpenApiReleaseEntity>()
                .select(OpenApiReleaseEntity::getOperationKey, OpenApiReleaseEntity::getApiNumber,
                        OpenApiReleaseEntity::getApiVersion, OpenApiReleaseEntity::getName,
                        OpenApiReleaseEntity::getHttpMethod, OpenApiReleaseEntity::getPath,
                        OpenApiReleaseEntity::getStatus)
                .in(OpenApiReleaseEntity::getOperationKey, operationKeys));
    }

    @Update("""
            UPDATE t_sys_openapi_release
            SET status = #{status}, version = version + 1, update_time = now(), update_user = #{updateUser}
            WHERE id = #{id} AND version = #{version}
            """)
    int updateStatus(@Param("id") Long id, @Param("version") Integer version,
            @Param("status") String status, @Param("updateUser") Long updateUser);
}
