package sm.domain.sys.openapi.home.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.openapi.home.model.vo.OpenApiRecentFailureVO;

@Mapper
public interface OpenApiHomeMapper {
    @Select("SELECT count(*) FROM t_sys_openapi_application WHERE enabled")
    long countEnabledApplications();

    @Select("SELECT count(*) FROM t_sys_openapi_release WHERE status = 'PUBLISHED'")
    long countPublishedVersions();

    record CallCounts(LocalDateTime startTime, String operationKey, String applicationNumber,
            long total, long failed, long todayTotal, long todaySuccess) {
    }

    // 固定同一个时间窗口，分区列不做转换。一次扫描兼顾分时统计与两种排行，限制返回行数。
    // 查询时刻通常不在整点，跨午夜的小时必须按原始请求时间分别统计今日数据。
    @Select("""
            WITH counts AS (
                SELECT date_bin(interval '1 hour', request_time, CAST(#{begin} AS timestamp)) AS start_time,
                       operation_key, application_number, count(*) AS total,
                       count(*) FILTER (WHERE result_type <> 'SUCCESS') AS failed,
                       count(*) FILTER (WHERE request_time >= #{today}) AS today_total,
                       count(*) FILTER (WHERE request_time >= #{today} AND result_type = 'SUCCESS') AS today_success
                FROM t_sys_openapi_invocation_log
                WHERE request_time >= #{begin} AND request_time < #{end}
                GROUP BY GROUPING SETS ((start_time), (operation_key), (application_number))
            )
            SELECT * FROM counts WHERE start_time IS NOT NULL
            UNION ALL
            (SELECT * FROM counts WHERE operation_key IS NOT NULL AND operation_key <> ''
             ORDER BY total DESC, operation_key LIMIT 5)
            UNION ALL
            (SELECT * FROM counts WHERE application_number IS NOT NULL AND application_number <> ''
             ORDER BY total DESC, application_number LIMIT 5)
            ORDER BY total DESC, operation_key, application_number
            """)
    List<CallCounts> counts(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end, @Param("today") LocalDateTime today);

    @Select("""
            SELECT id, request_time, operation_key, application_number, result_type
            FROM t_sys_openapi_invocation_log
            WHERE request_time >= #{begin} AND request_time < #{end} AND result_type <> 'SUCCESS'
            ORDER BY request_time DESC, id DESC LIMIT 5
            """)
    List<OpenApiRecentFailureVO> recentFailures(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);
}
