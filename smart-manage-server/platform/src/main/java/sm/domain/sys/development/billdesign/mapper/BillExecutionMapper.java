package sm.domain.sys.development.billdesign.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface BillExecutionMapper {
    record Entry(String executionId, String objectKey, int publishedVersion, long orgId, long operatorId, String commandKey, String handlerKey, long elapsedMicros,
            String phases, String outcome, String reason, boolean notifyUser) {
    }

    record History(String executionId, String objectKey, int publishedVersion, String commandKey, String handlerKey, long elapsedMicros, String phases,
            String outcome, String reason, LocalDateTime createTime, String delivery, int attempts, String deliveryReason) {
    }

    record Notice(String executionId, long operatorId, String commandKey, LocalDateTime createTime, int attempts) {
    }

    @Insert("""
        INSERT INTO t_sys_bill_operation_execution
        (execution_id,object_key,published_version,org_id,operator_id,command_key,handler_key,elapsed_micros,phases,outcome,reason,delivery,next_attempt)
        VALUES (#{executionId},#{objectKey},#{publishedVersion},#{orgId},#{operatorId},#{commandKey},#{handlerKey},#{elapsedMicros},
                CAST(#{phases} AS jsonb),#{outcome},#{reason},CASE WHEN #{notifyUser} THEN 'PENDING' ELSE 'NONE' END,
                CASE WHEN #{notifyUser} THEN localtimestamp END)
        """)
    int insertExecution(Entry entry);

    @Select("""
        <script>
        SELECT execution_id,object_key,published_version,command_key,handler_key,elapsed_micros,phases::text AS phases,
               outcome,reason,create_time,delivery,attempts,delivery_reason
        FROM t_sys_bill_operation_execution WHERE org_id=#{orgId} AND (object_key,published_version) IN
        <foreach collection="versions" index="object" item="version" open="(" close=")" separator=",">(#{object},#{version})</foreach>
        ORDER BY create_time DESC,execution_id LIMIT 100
        </script>
        """)
    List<History> history(long orgId, Map<String, Integer> versions);

    // 短事务只领取一条，超时后可重新领取。过期处理者不得覆盖新一轮结果。
    @Select(value = """
        WITH candidate AS (
            SELECT execution_id FROM t_sys_bill_operation_execution WHERE delivery IN ('PENDING','SENDING') AND next_attempt <= localtimestamp
            ORDER BY next_attempt,execution_id LIMIT 1 FOR UPDATE SKIP LOCKED
        )
        UPDATE t_sys_bill_operation_execution SET delivery='SENDING',attempts=attempts+1,next_attempt=localtimestamp+interval '2 minutes'
        WHERE execution_id IN (SELECT execution_id FROM candidate)
        RETURNING execution_id,operator_id,command_key,create_time,attempts
        """, affectData = true)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Notice claim();

    @Update("""
        UPDATE t_sys_bill_operation_execution SET delivery=#{state},delivery_reason=#{reason},
               next_attempt=CASE WHEN #{state}='PENDING' THEN localtimestamp+interval '1 minute'*#{attempt} END
        WHERE execution_id=#{executionId} AND delivery='SENDING' AND attempts=#{attempt}
        """)
    int finish(String executionId, int attempt, String state, String reason);

    @Delete("""
        DELETE FROM t_sys_bill_operation_execution WHERE execution_id IN (
            SELECT execution_id FROM t_sys_bill_operation_execution WHERE create_time < localtimestamp-interval '90 days'
            AND delivery IN ('NONE','SENT','FAILED') ORDER BY create_time LIMIT 500 FOR UPDATE SKIP LOCKED)
        """)
    int purge();
}
