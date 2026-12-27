package sm.domain.sys.message.home.mapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.message.home.model.vo.BroadcastSummaryVO;
import sm.domain.sys.message.home.model.vo.EmailDayVO;

@Mapper
public interface MessageHomeMapper {
    record QueueCounts(long pending, long retryWait, long oldestWaitSeconds) {
    }

    // 退避期间尚未就绪的任务计入重试数，但不计入积压时长。
    @Select("""
            SELECT COUNT(*) FILTER (WHERE status = 'PENDING') AS pending,
                   COUNT(*) FILTER (WHERE status = 'RETRY_WAIT') AS retry_wait,
                   GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (CAST(#{now} AS timestamp)
                       - MIN(COALESCE(next_attempt_time, create_time))
                         FILTER (WHERE valid_until IS NULL OR valid_until > #{now})))))::bigint AS oldest_wait_seconds
            FROM t_sys_email_task WHERE status IN ('PENDING', 'RETRY_WAIT')
            """)
    QueueCounts queue(@Param("now") LocalDateTime now);

    @Select("""
            SELECT completed_time::date AS date,
                   COUNT(*) FILTER (WHERE status = 'SUCCESS') AS accepted,
                   COUNT(*) FILTER (WHERE status = 'FAILED') AS failed,
                   COUNT(*) FILTER (WHERE status = 'UNKNOWN') AS unknown
            FROM t_sys_email_task
            WHERE completed_time >= #{begin} AND completed_time < #{end}
              AND status IN ('SUCCESS','FAILED','UNKNOWN')
            GROUP BY completed_time::date
            """)
    List<EmailDayVO> daily(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);

    @Select("""
            SELECT CAST(#{today} AS date) AS today,
                   COUNT(*) FILTER (WHERE status IN ('PENDING','PUBLISHING')) AS pending,
                   COUNT(*) FILTER (WHERE status = 'FAILED') AS failed,
                   COUNT(*) FILTER (WHERE status = 'PUBLISHED') AS published
            FROM t_sys_inbox_message
            WHERE scene_key = 'admin.broadcast' AND audience_type = 'ALL_ENABLED_USERS'
              AND (status IN ('PENDING','PUBLISHING','FAILED')
                OR (status = 'PUBLISHED' AND publish_time >= #{begin} AND publish_time < #{end}))
            """)
    BroadcastSummaryVO broadcast(@Param("today") LocalDate today, @Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);
}
