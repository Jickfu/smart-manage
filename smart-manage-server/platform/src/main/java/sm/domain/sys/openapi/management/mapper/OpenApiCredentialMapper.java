package sm.domain.sys.openapi.management.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.openapi.management.model.entity.OpenApiCredentialEntity;

@Mapper
public interface OpenApiCredentialMapper extends BaseMapper<OpenApiCredentialEntity> {
    record Usage(Long applicationId, int validCount, int expiringCount, LocalDateTime lastUsedAt) {
    }

    // 最近使用时间包含现已停用的历史凭据；临期数仅统计仍可用的凭据。
    @Select("""
            <script>
            SELECT application_id,
                   count(*) FILTER (WHERE valid)::integer AS valid_count,
                   count(*) FILTER (WHERE valid AND expires_at &lt;= #{warningTime})::integer AS expiring_count,
                   max(last_used_at) AS last_used_at
            FROM (
                SELECT credential.application_id, credential.last_used_at, credential.expires_at,
                       credential.enabled AND credential.encryption_algorithm = app.encryption_algorithm
                       AND (credential.expires_at IS NULL OR credential.expires_at > #{now}) AS valid
                FROM t_sys_openapi_credential credential
                JOIN t_sys_openapi_application app ON app.id = credential.application_id
                WHERE credential.application_id IN
                <foreach collection="applicationIds" item="applicationId" open="(" separator="," close=")">
                    #{applicationId}
                </foreach>
            ) AS credentials
            GROUP BY application_id
            </script>
            """)
    List<Usage> selectUsage(@Param("applicationIds") List<Long> applicationIds,
            @Param("now") LocalDateTime now, @Param("warningTime") LocalDateTime warningTime);

    /** 使用时间是运行统计，不推进编辑版本；并发到达的旧请求不得覆盖较新的时间。 */
    @Update("""
            UPDATE t_sys_openapi_credential
            SET last_used_at = #{usedAt}
            WHERE key_id = #{keyId}
              AND (last_used_at IS NULL OR last_used_at < #{usedAt})
            """)
    int updateLastUsedAt(@Param("keyId") String keyId, @Param("usedAt") LocalDateTime usedAt);
}
