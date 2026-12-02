package sm.domain.sys.base.openapi.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.base.openapi.model.entity.OpenApiCredentialEntity;

@Mapper
public interface OpenApiCredentialMapper extends BaseMapper<OpenApiCredentialEntity> {
    /** 使用时间是运行统计，不推进编辑版本；并发到达的旧请求不得覆盖较新的时间。 */
    @Update("""
            UPDATE t_sys_openapi_credential
            SET last_used_at = #{usedAt}
            WHERE key_id = #{keyId}
              AND (last_used_at IS NULL OR last_used_at < #{usedAt})
            """)
    int updateLastUsedAt(@Param("keyId") String keyId, @Param("usedAt") LocalDateTime usedAt);
}
