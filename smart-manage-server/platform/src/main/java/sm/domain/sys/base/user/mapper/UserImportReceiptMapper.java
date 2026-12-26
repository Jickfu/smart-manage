package sm.domain.sys.base.user.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.user.model.entity.UserImportReceiptEntity;

@Mapper
public interface UserImportReceiptMapper extends BaseMapper<UserImportReceiptEntity> {
    // 唯一索引仲裁多实例并发。只有插入成功的请求可执行后续批次。
    @Insert("""
            INSERT INTO t_sys_user_import_receipt (id, request_id, owner_user_id, request_digest, result_json)
            VALUES (#{id}, #{requestId}, #{ownerUserId}, #{requestDigest}, #{resultJson})
            ON CONFLICT (request_id) DO NOTHING
            """)
    int reserve(UserImportReceiptEntity receipt);

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            SELECT * FROM t_sys_user_import_receipt
            WHERE NOT summarized AND update_time < localtimestamp - interval '24 hours'
            ORDER BY update_time, id
            LIMIT 10 FOR UPDATE SKIP LOCKED
            """)
    List<UserImportReceiptEntity> lockExpired();

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            SELECT * FROM t_sys_user_import_receipt WHERE request_id = #{requestId}
            """)
    UserImportReceiptEntity find(@Param("requestId") String requestId);

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            SELECT * FROM t_sys_user_import_receipt WHERE request_id = #{requestId} FOR UPDATE
            """)
    UserImportReceiptEntity lock(@Param("requestId") String requestId);
}
