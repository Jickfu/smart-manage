package sm.domain.sys.message.email.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.message.email.model.entity.EmailTaskEntity;

@Mapper
public interface EmailTaskMapper extends BaseMapper<EmailTaskEntity> {
    @Insert("""
        INSERT INTO t_sys_email_task
            (id, scene_key, idempotency_key, account_id, account_number, from_address, from_name,
             to_addresses, cc_addresses, bcc_addresses, subject, html_body, text_body, sensitive_content,
             html_body_cipher, text_body_cipher, status, attempt_count, max_attempts, next_attempt_time,
             trace_id, create_time, create_user, source_task_id, request_digest, valid_until, issuance_scope)
        VALUES (#{id}, #{sceneKey}, #{idempotencyKey}, #{accountId}, #{accountNumber}, #{fromAddress}, #{fromName},
                #{toAddresses}, #{ccAddresses}, #{bccAddresses}, #{subject}, #{htmlBody}, #{textBody}, #{sensitiveContent},
                #{htmlBodyCipher}, #{textBodyCipher}, #{status}, #{attemptCount}, #{maxAttempts}, #{nextAttemptTime},
                #{traceId}, #{createTime}, #{createUser}, #{sourceTaskId}, #{requestDigest}, #{validUntil}, #{issuanceScope})
        ON CONFLICT (idempotency_key) DO NOTHING
        """)
    int insertOnce(EmailTaskEntity task);

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
        WITH candidate AS (
          SELECT id,version FROM t_sys_email_task
          WHERE status IN ('PENDING','RETRY_WAIT') AND (next_attempt_time IS NULL OR next_attempt_time <= LOCALTIMESTAMP)
            AND (valid_until IS NULL OR valid_until > LOCALTIMESTAMP)
          ORDER BY create_time, id FOR UPDATE SKIP LOCKED LIMIT 1
        )
        UPDATE t_sys_email_task a SET status='SENDING', started_time=LOCALTIMESTAMP, update_time=LOCALTIMESTAMP,
               next_attempt_time=NULL, attempt_count=attempt_count+1, version=a.version+1
        FROM candidate b WHERE a.id=b.id AND a.version=b.version RETURNING a.*
        """, affectData = true)
    EmailTaskEntity claimNext();

    /** 即使自动重试尚未到期，失效验证码也应尽快清除密文。每轮限量处理，不占正常领取批次。 */
    @Update("""
        WITH expired AS (
          SELECT id,version FROM t_sys_email_task
          WHERE status IN ('PENDING','RETRY_WAIT') AND valid_until <= LOCALTIMESTAMP
          ORDER BY valid_until,id FOR UPDATE SKIP LOCKED LIMIT 100
        )
        UPDATE t_sys_email_task a SET status='CANCELLED',completed_time=LOCALTIMESTAMP,update_time=LOCALTIMESTAMP,
               version=a.version+1,next_attempt_time=NULL,html_body_cipher=NULL,text_body_cipher=NULL,
               error_category='CODE_EXPIRED',error_message='验证码已过期，取消投递'
        FROM expired b WHERE a.id=b.id AND a.version=b.version
        """)
    int cancelExpired();

    /** 最多 50 个地址，单次读取超时上限 60 秒。给逐地址交互留足余量，超时后绝不自动重发。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
        WITH stale AS (
          SELECT id,version FROM t_sys_email_task
          WHERE status='SENDING' AND started_time < LOCALTIMESTAMP - interval '2 hours'
          ORDER BY started_time,id FOR UPDATE SKIP LOCKED LIMIT 100
        ), expired AS (
          UPDATE t_sys_email_task a SET status='UNKNOWN',completed_time=LOCALTIMESTAMP,update_time=LOCALTIMESTAMP,
                 version=a.version+1,next_attempt_time=NULL,html_body_cipher=NULL,text_body_cipher=NULL,
                 error_category='DELIVERY_INTERRUPTED',error_message='投递中断，无法确认 SMTP 是否已接收'
          FROM stale b WHERE a.id=b.id AND a.version=b.version
          RETURNING a.id,a.attempt_count,a.error_category,a.error_message
        ), closed_attempts AS (
          UPDATE t_sys_email_attempt a SET status='UNKNOWN',completed_time=LOCALTIMESTAMP,
                 error_category=b.error_category,error_message=b.error_message
          FROM expired b WHERE a.task_id=b.id AND a.attempt_no=b.attempt_count AND a.status='SENDING'
          RETURNING a.task_id
        )
        SELECT count(*) FROM expired
        """, affectData = true)
    int recoverInterrupted();
}
