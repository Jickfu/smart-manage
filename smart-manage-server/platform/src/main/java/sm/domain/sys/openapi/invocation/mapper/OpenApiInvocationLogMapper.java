package sm.domain.sys.openapi.invocation.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.openapi.invocation.model.entity.OpenApiInvocationLogEntity;

@Mapper
public interface OpenApiInvocationLogMapper extends BaseMapper<OpenApiInvocationLogEntity> {
    // 未识别调用方的请求也计入总数和耗时，只有活跃应用数排除空 ID。按请求数加权后再取整。
    @Select("""
            SELECT coalesce(sum(calls), 0)::bigint AS total_count,
                   coalesce(sum(successes), 0)::bigint AS success_count,
                   coalesce(round(sum(total_duration) / nullif(sum(calls), 0)), 0) AS average_duration_ms,
                   count(application_id) AS application_count
            FROM (
                SELECT application_id, count(*) AS calls,
                       count(*) FILTER (WHERE result_type = 'SUCCESS') AS successes,
                       sum(duration_ms) AS total_duration
                FROM t_sys_openapi_invocation_log
                WHERE request_time >= #{begin} AND request_time < #{end}
                GROUP BY application_id
            ) AS by_application
            """)
    Map<String, Object> selectLast24HoursSummary(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);

    @Select("""
            SELECT operation_key, count(*) AS call_count,
                   count(*) FILTER (WHERE result_type = 'SUCCESS') AS success_count,
                   coalesce(round(avg(duration_ms)), 0) AS average_duration_ms
            FROM t_sys_openapi_invocation_log
            WHERE request_time >= #{begin} AND request_time < #{end}
            GROUP BY operation_key ORDER BY call_count DESC, operation_key
            """)
    List<Map<String, Object>> selectLast24HoursByOperation(
            @Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);
}
