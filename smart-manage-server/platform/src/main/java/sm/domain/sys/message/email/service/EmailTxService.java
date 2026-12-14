package sm.domain.sys.message.email.service;

import java.time.LocalDateTime;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.message.email.mapper.EmailAccountMapper;
import sm.domain.sys.message.email.mapper.EmailAttemptMapper;
import sm.domain.sys.message.email.mapper.EmailTaskMapper;
import sm.domain.sys.message.email.model.entity.EmailAccountEntity;
import sm.domain.sys.message.email.model.entity.EmailAttemptEntity;
import sm.domain.sys.message.email.model.entity.EmailTaskEntity;
import sm.domain.sys.message.email.model.form.AccountSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.crypto.Sm4Cipher;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class EmailTxService {
    private final EmailAccountMapper accountMapper;
    private final EmailTaskMapper taskMapper;
    private final EmailAttemptMapper attemptMapper;
    private final Sm4Cipher sm4Helper;

    Long saveAccount(AccountSaveForm form) {
        EmailAccountEntity entity = form.id() == null ? new EmailAccountEntity() : requireAccount(form.id());
        if (form.id() != null && !Objects.equals(entity.getVersion(), form.version())) {
            conflict();
        }
        if (form.id() == null) {
            entity.setEnabled(false);
        }
        if (form.id() == null && (form.password() == null || form.password().isBlank())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "SMTP 密码或授权码不能为空");
        }
        if (Boolean.TRUE.equals(form.defaultAccount()) && !Boolean.TRUE.equals(entity.getEnabled())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "停用的发信账号不能设为默认账号，请先在列表中启用");
        }
        if (Boolean.TRUE.equals(form.defaultAccount())) {
            for (EmailAccountEntity other : accountMapper.selectList(new LambdaQueryWrapper<EmailAccountEntity>()
                    .eq(EmailAccountEntity::getDefaultAccount, true)
                    .ne(form.id() != null, EmailAccountEntity::getId, form.id()))) {
                other.setDefaultAccount(false);
                accountMapper.updateById(other);
            }
        }
        entity.setNumber(form.number().trim());
        entity.setName(form.name().trim());
        entity.setHost(form.host().trim());
        entity.setPort(form.port());
        entity.setSecurityMode(form.securityMode());
        entity.setUsername(form.username().trim());
        if (form.password() != null && !form.password().isBlank()) {
            entity.setPasswordCipher(sm4Helper.encrypt(form.password()));
        }
        entity.setFromAddress(form.fromAddress().trim());
        entity.setFromName(trim(form.fromName()));
        entity.setReplyTo(trim(form.replyTo()));
        entity.setDefaultAccount(form.defaultAccount());
        entity.setAllowManual(form.allowManual());
        entity.setConnectionTimeoutMs(form.connectionTimeoutMs());
        entity.setReadTimeoutMs(form.readTimeoutMs());
        entity.setDescription(trim(form.description()));
        int changed = form.id() == null ? accountMapper.insert(entity) : accountMapper.updateById(entity);
        if (changed != 1) {
            conflict();
        }
        return entity.getId();
    }

    void enable(Long id, Integer version, boolean enabled) {
        EmailAccountEntity entity = requireAccount(id);
        if (!Objects.equals(entity.getVersion(), version)) {
            conflict();
        }
        entity.setEnabled(enabled);
        if (!enabled) {
            entity.setDefaultAccount(false);
        }
        if (accountMapper.updateById(entity) != 1) {
            conflict();
        }
    }

    void delete(Long id, Integer version) {
        EmailAccountEntity entity = requireAccount(id);
        if (!Objects.equals(entity.getVersion(), version)) {
            conflict();
        }
        if (taskMapper.selectCount(new LambdaQueryWrapper<EmailTaskEntity>().eq(EmailTaskEntity::getAccountId, id)) > 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "发信账号已有发送记录，只能停用");
        }
        if (accountMapper.delete(new LambdaQueryWrapper<EmailAccountEntity>()
                .eq(EmailAccountEntity::getId, id)
                .eq(EmailAccountEntity::getVersion, version)) != 1) {
            conflict();
        }
    }

    Long insertTask(EmailTaskEntity task) {
        if (taskMapper.insert(task) != 1) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "创建邮件投递任务失败");
        }
        return task.getId();
    }

    Long insertNotification(EmailTaskEntity task) {
        // 仅幂等键冲突时跳过插入，避免唯一键异常使调用者的事务失效。另发查询才能看到并发提交的任务。
        if (taskMapper.insertNotification(task) == 1) {
            return task.getId();
        }
        EmailTaskEntity existing = taskMapper.selectOne(new LambdaQueryWrapper<EmailTaskEntity>()
                .select(EmailTaskEntity::getId)
                .eq(EmailTaskEntity::getIdempotencyKey, task.getIdempotencyKey()));
        if (existing == null) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "读取已有邮件投递任务失败");
        }
        return existing.getId();
    }

    void cancel(Long id, Integer version) {
        EmailTaskEntity task = requireTask(id);
        if (!Objects.equals(task.getVersion(), version)) {
            conflict();
        }
        if (!"PENDING".equals(task.getStatus()) && !"RETRY_WAIT".equals(task.getStatus())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "只有等待发送的邮件可以取消");
        }
        task.setStatus("CANCELLED");
        task.setCompletedTime(LocalDateTime.now());
        task.setErrorCategory(null);
        task.setErrorMessage(null);
        clearDeliveryData(task);
        if (taskMapper.updateById(task) != 1) {
            conflict();
        }
    }

    int recoverInterrupted() {
        // 历史领取中断时可能还没有尝试记录，按实际回收的任务数统计。
        return taskMapper.recoverInterrupted();
    }

    static void setSender(EmailTaskEntity task, EmailAccountEntity account) {
        task.setAccountId(account.getId());
        task.setAccountNumber(account.getNumber());
        task.setFromAddress(account.getFromAddress());
        task.setFromName(account.getFromName());
    }

    record Delivery(EmailTaskEntity task, EmailAttemptEntity attempt, EmailAccountEntity account) {
    }

    /** 一封一领，尝试记录与领取一起提交。调用 SMTP 前必须先拿到该事务的提交结果。 */
    Delivery beginAttempt(String instanceId, String traceId) {
        EmailTaskEntity task = taskMapper.claimNext();
        if (task == null) {
            return null;
        }
        // 每次领取按当前账号生成发件人快照，提交后 SMTP 沿用同一份配置，避免记录和邮件头错位。
        EmailAccountEntity account = requireAccount(task.getAccountId());
        if (!Objects.equals(task.getAccountNumber(), account.getNumber())
                || !Objects.equals(task.getFromAddress(), account.getFromAddress())
                || !Objects.equals(task.getFromName(), account.getFromName())) {
            setSender(task, account);
            if (taskMapper.updateById(task) != 1) {
                throw new IllegalStateException("更新邮件发件人快照失败");
            }
        }
        EmailAttemptEntity attempt = new EmailAttemptEntity();
        attempt.setTaskId(task.getId());
        attempt.setAttemptNo(task.getAttemptCount());
        attempt.setStatus("SENDING");
        attempt.setStartedTime(task.getStartedTime());
        attempt.setInstanceId(instanceId);
        attempt.setTraceId(traceId);
        if (attemptMapper.insert(attempt) != 1) {
            throw new IllegalStateException("创建邮件尝试记录失败");
        }
        return new Delivery(task, attempt, account);
    }

    void finishAttempt(EmailTaskEntity task, EmailAttemptEntity attempt) {
        if (!"RETRY_WAIT".equals(task.getStatus())) {
            clearDeliveryData(task);
        }
        // 超时回收已递增版本，旧发送者不能把 UNKNOWN 改回成功或重新进入等待。
        if (taskMapper.updateById(task) != 1 || attemptMapper.updateById(attempt) != 1) {
            throw new IllegalStateException("邮件任务状态更新失败");
        }
    }

    private static void clearDeliveryData(EmailTaskEntity task) {
        task.setNextAttemptTime(null);
        task.setHtmlBodyCipher(null);
        task.setTextBodyCipher(null);
    }

    EmailAccountEntity requireAccount(Long id) {
        EmailAccountEntity entity = accountMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "发信账号不存在");
        }
        return entity;
    }

    EmailTaskEntity requireTask(Long id) {
        EmailTaskEntity entity = taskMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "邮件发送记录不存在");
        }
        return entity;
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void conflict() {
        throw new BizException(ResultEnum.DATA_CONFLICT, "数据已被其他用户修改，请刷新后重试");
    }
}
