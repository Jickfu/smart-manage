package sm.domain.sys.message.email.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.angus.mail.smtp.SMTPTransport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.message.email.contract.EmailNotificationCommand;
import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.domain.sys.message.email.contract.SensitiveEmailNotificationCommand;
import sm.domain.sys.message.email.mapper.EmailAccountMapper;
import sm.domain.sys.message.email.mapper.EmailAttemptMapper;
import sm.domain.sys.message.email.mapper.EmailTaskMapper;
import sm.domain.sys.message.email.model.entity.EmailAccountEntity;
import sm.domain.sys.message.email.model.entity.EmailAttemptEntity;
import sm.domain.sys.message.email.model.entity.EmailTaskEntity;
import sm.domain.sys.message.email.model.form.AccountEnableForm;
import sm.domain.sys.message.email.model.form.AccountListForm;
import sm.domain.sys.message.email.model.form.AccountSaveForm;
import sm.domain.sys.message.email.model.form.AccountTestForm;
import sm.domain.sys.message.email.model.form.ComposeForm;
import sm.domain.sys.message.email.model.form.RecordListForm;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.crypto.Sm4Cipher;
import sm.system.util.TraceIdUtil;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailService implements EmailNotificationSender {
    private static final Set<String> SECURITY_MODES = Set.of("NONE", "STARTTLS", "SSL_TLS");
    private static final Set<String> TASK_STATUSES = Set.of("PENDING", "SENDING", "SUCCESS", "RETRY_WAIT", "FAILED", "UNKNOWN", "CANCELLED");
    private static final Map<String, ListQueryUtil.Field<EmailAccountEntity>> ACCOUNT_LIST_FIELDS = Map.of(
            "number", ListQueryUtil.string(EmailAccountEntity::getNumber, true),
            "name", ListQueryUtil.string(EmailAccountEntity::getName, true),
            "fromAddress", ListQueryUtil.string(EmailAccountEntity::getFromAddress, false),
            "securityMode", ListQueryUtil.enumeration(EmailAccountEntity::getSecurityMode, false),
            "enabled", ListQueryUtil.bool(EmailAccountEntity::getEnabled, true),
            "defaultAccount", ListQueryUtil.bool(EmailAccountEntity::getDefaultAccount, false));
    private static final Map<String, ListQueryUtil.Field<EmailTaskEntity>> RECORD_LIST_FIELDS = Map.of(
            "subject", ListQueryUtil.string(EmailTaskEntity::getSubject, true),
            "toAddresses", ListQueryUtil.string(EmailTaskEntity::getToAddresses, false),
            "accountNumber", ListQueryUtil.string(EmailTaskEntity::getAccountNumber, false),
            "status", ListQueryUtil.enumeration(EmailTaskEntity::getStatus, true),
            "attemptCount", ListQueryUtil.number(EmailTaskEntity::getAttemptCount, false),
            "createTime", ListQueryUtil.dateTime(EmailTaskEntity::getCreateTime, true));
    private final EmailAccountMapper accountMapper;
    private final UserReferenceReader userReferenceReader;
    private final EmailTaskMapper taskMapper;
    private final EmailAttemptMapper attemptMapper;
    private final EmailTxService txService;
    private final Sm4Cipher sm4Helper;
    private final JsonMapper jsonMapper;
    @Value("${smart-manage.system.runtime.instance-id:unknown}")
    private String instanceId;

    @AdministratorOnly
    public PageData<Map<String, Object>> accountList(AccountListForm form) {
        LambdaQueryWrapper<EmailAccountEntity> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(form.getKeyword())) {
            query.and(wrapper -> wrapper.like(EmailAccountEntity::getNumber, form.getKeyword().trim()).or().like(EmailAccountEntity::getName, form.getKeyword().trim()));
        }
        if (form.getEnabled() != null) {
            query.eq(EmailAccountEntity::getEnabled, form.getEnabled());
        }
        ListQueryUtil.apply(query, form, ACCOUNT_LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            query.orderByDesc(EmailAccountEntity::getDefaultAccount).orderByAsc(EmailAccountEntity::getNumber);
        }
        Page<EmailAccountEntity> page = accountMapper.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), query);
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(), page.getRecords().stream().map(this::accountMap).toList());
    }

    @AdministratorOnly
    public Map<String, Object> accountDetail(Long id) {
        return accountMap(txService.requireAccount(id));
    }

    @BizLog(value = "保存发信账号", recordRequest = false)
    @AdministratorOnly
    public Long saveAccount(AccountSaveForm form) {
        if (!SECURITY_MODES.contains(form.securityMode())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不支持的 SMTP 安全模式");
        }
        try {
            return txService.saveAccount(form);
        } catch (DuplicateKeyException exception) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "账号编码已存在或默认账号发生冲突");
        }
    }

    @BizLog("启停发信账号")
    @AdministratorOnly
    public void enableAccount(AccountEnableForm form) {
        txService.enable(form.id(), form.version(), form.enabled());
    }

    @BizLog("删除发信账号")
    @AdministratorOnly
    public void deleteAccount(Long id, Integer version) {
        txService.delete(id, version);
    }

    @AdministratorOnly
    public List<Map<String, Object>> manualAccountOptions() {
        return accountMapper.selectList(new LambdaQueryWrapper<EmailAccountEntity>().eq(EmailAccountEntity::getEnabled, true).eq(EmailAccountEntity::getAllowManual, true).orderByDesc(EmailAccountEntity::getDefaultAccount).orderByAsc(EmailAccountEntity::getName))
                .stream().map(account -> map("id", account.getId(), "number", account.getNumber(), "name", account.getName(), "defaultAccount", account.getDefaultAccount(), "fromAddress", account.getFromAddress())).toList();
    }

    @BizLog(value = "测试发信账号", recordRequest = false)
    @AdministratorOnly
    public String testAccount(AccountTestForm form) {
        EmailAccountEntity account = txService.requireAccount(form.accountId());
        if (StringUtils.hasText(form.recipient())) {
            try {
                sendSmtp(account, List.of(form.recipient().trim()), List.of(), List.of(), "Smart Manage 邮件配置测试", "<p>这是一封来自 Smart Manage 的 SMTP 配置测试邮件。</p>", "这是一封来自 Smart Manage 的 SMTP 配置测试邮件。");
            } catch (SmtpDeliveryException failure) {
                throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, failure.getMessage());
            }
            return "测试邮件已被 SMTP 服务器接受";
        }
        testConnection(account);
        return "SMTP 连接与认证成功";
    }

    @BizLog(value = "管理员发送邮件", recordRequest = false)
    @AdministratorOnly
    public Long compose(ComposeForm form) {
        validateRecipientCount(form.toUserIds(), form.ccUserIds(), form.bccUserIds());
        EmailHtmlPolicy.validate(form.htmlBody());
        EmailAccountEntity account = resolveManualAccount(form.accountId());
        EmailTaskEntity task = new EmailTaskEntity();
        task.setSceneKey("admin.manual");
        task.setIdempotencyKey("admin.manual:" + UUID.randomUUID());
        task.setAccountId(account.getId());
        task.setAccountNumber(account.getNumber());
        task.setFromAddress(account.getFromAddress());
        task.setFromName(account.getFromName());
        task.setToAddresses(json(resolveUserAddresses(form.toUserIds())));
        task.setCcAddresses(json(resolveUserAddresses(form.ccUserIds())));
        task.setBccAddresses(json(resolveUserAddresses(form.bccUserIds())));
        task.setSubject(form.subject().trim());
        task.setHtmlBody(form.htmlBody());
        task.setTextBody(form.textBody());
        task.setStatus("PENDING");
        task.setAttemptCount(0);
        task.setMaxAttempts(3);
        task.setNextAttemptTime(LocalDateTime.now());
        task.setTraceId(TraceIdUtil.getTraceId());
        return txService.insertTask(task);
    }

    /** 系统场景邮件只使用启用的全局默认账号，并以调用方提供的稳定键保证任务幂等。 */
    @Override
    public Long enqueue(EmailNotificationCommand command) {
        if (command == null || !StringUtils.hasText(command.sceneKey())
                || !StringUtils.hasText(command.idempotencyKey())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统邮件场景和幂等键不能为空");
        }
        validateRecipientCount(command.recipientUserIds(), List.of(), List.of());
        if (command.recipientUserIds() == null || command.recipientUserIds().isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统邮件接收人不能为空");
        }
        EmailHtmlPolicy.validate(command.htmlBody());
        EmailAccountEntity account = resolveManualAccount(null);
        EmailTaskEntity task = new EmailTaskEntity();
        task.setSceneKey(command.sceneKey().trim());
        task.setIdempotencyKey(command.idempotencyKey().trim());
        task.setAccountId(account.getId());
        task.setAccountNumber(account.getNumber());
        task.setFromAddress(account.getFromAddress());
        task.setFromName(account.getFromName());
        task.setToAddresses(json(resolveUserAddresses(command.recipientUserIds())));
        task.setCcAddresses("[]");
        task.setBccAddresses("[]");
        task.setSubject(command.subject().trim());
        task.setHtmlBody(command.htmlBody());
        task.setTextBody(command.textBody());
        task.setStatus("PENDING");
        task.setAttemptCount(0);
        task.setMaxAttempts(3);
        task.setNextAttemptTime(LocalDateTime.now());
        task.setTraceId(TraceIdUtil.getTraceId());
        try {
            return txService.insertTask(task);
        } catch (DuplicateKeyException exception) {
            EmailTaskEntity existing = taskMapper.selectOne(new LambdaQueryWrapper<EmailTaskEntity>()
                    .eq(EmailTaskEntity::getIdempotencyKey, command.idempotencyKey().trim()));
            if (existing == null) {
                throw exception;
            }
            return existing.getId();
        }
    }

    @Override
    public Long enqueueSensitive(SensitiveEmailNotificationCommand command) {
        if (command == null || !StringUtils.hasText(command.sceneKey())
                || !StringUtils.hasText(command.idempotencyKey())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "敏感邮件场景和幂等键不能为空");
        }
        if (command.recipientAddresses() == null || command.recipientAddresses().isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "敏感邮件接收人不能为空");
        }
        validateRecipientCount(command.recipientAddresses(), List.of(), List.of());
        EmailHtmlPolicy.validate(command.htmlBody());
        EmailAccountEntity account = resolveManualAccount(null);
        EmailTaskEntity task = new EmailTaskEntity();
        task.setSceneKey(command.sceneKey().trim());
        task.setIdempotencyKey(command.idempotencyKey().trim());
        task.setAccountId(account.getId());
        task.setAccountNumber(account.getNumber());
        task.setFromAddress(account.getFromAddress());
        task.setFromName(account.getFromName());
        task.setToAddresses(json(command.recipientAddresses().stream().map(String::trim).toList()));
        task.setCcAddresses("[]");
        task.setBccAddresses("[]");
        task.setSubject(command.subject().trim());
        task.setHtmlBody("");
        task.setTextBody(null);
        task.setSensitiveContent(true);
        task.setHtmlBodyCipher(sm4Helper.encrypt(command.htmlBody()));
        task.setTextBodyCipher(StringUtils.hasText(command.textBody()) ? sm4Helper.encrypt(command.textBody()) : null);
        task.setStatus("PENDING");
        task.setAttemptCount(0);
        task.setMaxAttempts(3);
        task.setNextAttemptTime(LocalDateTime.now());
        task.setTraceId(TraceIdUtil.getTraceId());
        try {
            return txService.insertTask(task);
        } catch (DuplicateKeyException exception) {
            EmailTaskEntity existing = taskMapper.selectOne(new LambdaQueryWrapper<EmailTaskEntity>()
                    .eq(EmailTaskEntity::getIdempotencyKey, command.idempotencyKey().trim()));
            if (existing == null) {
                throw exception;
            }
            return existing.getId();
        }
    }

    @AdministratorOnly
    public PageData<Map<String, Object>> recordList(RecordListForm form) {
        LambdaQueryWrapper<EmailTaskEntity> query = new LambdaQueryWrapper<>();
        // 列表仅加载 taskListMap 所需的摘要，正文及密文留给详情读取。
        query.select(EmailTaskEntity::getId, EmailTaskEntity::getSourceTaskId, EmailTaskEntity::getSceneKey,
                EmailTaskEntity::getAccountId, EmailTaskEntity::getAccountNumber, EmailTaskEntity::getFromAddress,
                EmailTaskEntity::getFromName, EmailTaskEntity::getToAddresses, EmailTaskEntity::getSubject,
                EmailTaskEntity::getSensitiveContent, EmailTaskEntity::getStatus, EmailTaskEntity::getAttemptCount,
                EmailTaskEntity::getMaxAttempts, EmailTaskEntity::getNextAttemptTime, EmailTaskEntity::getCompletedTime,
                EmailTaskEntity::getErrorCategory, EmailTaskEntity::getErrorMessage, EmailTaskEntity::getTraceId,
                EmailTaskEntity::getCreateUser, EmailTaskEntity::getCreateTime, EmailTaskEntity::getVersion);
        if (StringUtils.hasText(form.getKeyword())) {
            query.and(wrapper -> wrapper.like(EmailTaskEntity::getSubject, form.getKeyword().trim()).or().like(EmailTaskEntity::getToAddresses, form.getKeyword().trim()));
        }
        if (StringUtils.hasText(form.getStatus())) {
            if (!TASK_STATUSES.contains(form.getStatus())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "邮件状态不合法");
            }
            query.eq(EmailTaskEntity::getStatus, form.getStatus());
        }
        if (form.getAccountId() != null) {
            query.eq(EmailTaskEntity::getAccountId, form.getAccountId());
        }
        ListQueryUtil.apply(query, form, RECORD_LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            query.orderByDesc(EmailTaskEntity::getCreateTime);
        }
        if (!ListQueryUtil.isSortedBy(form, "id")) {
            query.orderByDesc(EmailTaskEntity::getId);
        }
        Page<EmailTaskEntity> page = taskMapper.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), query);
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(), page.getRecords().stream().map(this::taskListMap).toList());
    }

    @AdministratorOnly
    public Map<String, Object> recordDetail(Long id) {
        EmailTaskEntity task = txService.requireTask(id);
        List<Map<String, Object>> attempts = attemptMapper.selectList(new LambdaQueryWrapper<EmailAttemptEntity>().eq(EmailAttemptEntity::getTaskId, id).orderByAsc(EmailAttemptEntity::getAttemptNo)).stream().map(this::attemptMap).toList();
        Map<String, Object> result = new LinkedHashMap<>(taskListMap(task));
        result.put("cc", addresses(task.getCcAddresses()));
        result.put("bcc", addresses(task.getBccAddresses()));
        result.put("htmlBody", Boolean.TRUE.equals(task.getSensitiveContent()) ? null : task.getHtmlBody());
        result.put("textBody", Boolean.TRUE.equals(task.getSensitiveContent()) ? null : task.getTextBody());
        result.put("sensitiveContent", Boolean.TRUE.equals(task.getSensitiveContent()));
        result.put("attempts", attempts);
        return result;
    }

    @BizLog("重新发送邮件")
    @AdministratorOnly
    public Long retry(Long id) {
        EmailTaskEntity source = txService.requireTask(id);
        if (Boolean.TRUE.equals(source.getSensitiveContent())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "敏感邮件不允许重新发送");
        }
        if (!"FAILED".equals(source.getStatus()) && !"UNKNOWN".equals(source.getStatus()) && !"CANCELLED".equals(source.getStatus())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "只有失败、未知或已取消的邮件可以重新发送");
        }
        EmailAccountEntity account = txService.requireAccount(source.getAccountId());
        if (!Boolean.TRUE.equals(account.getEnabled())) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "原发信账号已停用，不能自动切换账号");
        }
        EmailTaskEntity task = copyTask(source);
        task.setSourceTaskId(source.getId());
        task.setIdempotencyKey("retry:" + source.getId() + ":" + UUID.randomUUID());
        return txService.insertTask(task);
    }

    @BizLog("取消邮件发送")
    @AdministratorOnly
    public void cancel(Long id, Integer version) {
        txService.cancel(id, version);
    }

    /** Quartz 集群任务入口；任务领取 SQL 使用 SKIP LOCKED，确保多实例不会正常重复领取。 */
    public int dispatchPending(int batchSize) {
        int safeBatchSize = Math.max(1, Math.min(batchSize, 100));
        int interrupted = txService.recoverInterrupted();
        if (interrupted > 0) {
            log.warn("中断邮件已标记为结果未知，不会自动重发: count={}", interrupted);
        }
        int claimed = 0;
        while (claimed < safeBatchSize) {
            EmailTxService.Delivery delivery = txService.beginAttempt(instanceId, TraceIdUtil.getTraceId());
            if (delivery == null) {
                break;
            }
            dispatch(delivery.task(), delivery.attempt());
            claimed++;
        }
        return claimed;
    }

    private void dispatch(EmailTaskEntity task, EmailAttemptEntity attempt) {
        int attemptNo = attempt.getAttemptNo();
        try {
            EmailAccountEntity account = txService.requireAccount(task.getAccountId());
            if (!Boolean.TRUE.equals(account.getEnabled())) {
                throw new MailConfigurationException("ACCOUNT_DISABLED", "发信账号已停用");
            }
            String htmlBody = Boolean.TRUE.equals(task.getSensitiveContent())
                    ? sm4Helper.decrypt(task.getHtmlBodyCipher())
                    : task.getHtmlBody();
            String textBody = Boolean.TRUE.equals(task.getSensitiveContent()) && StringUtils.hasText(task.getTextBodyCipher())
                    ? sm4Helper.decrypt(task.getTextBodyCipher())
                    : task.getTextBody();
            sendSmtp(account, addresses(task.getToAddresses()), addresses(task.getCcAddresses()), addresses(task.getBccAddresses()), task.getSubject(), htmlBody, textBody);
            LocalDateTime completed = LocalDateTime.now();
            attempt.setStatus("SUCCESS");
            attempt.setCompletedTime(completed);
            task.setStatus("SUCCESS");
            task.setCompletedTime(completed);
            task.setErrorCategory(null);
            task.setErrorMessage(null);
        } catch (Exception exception) {
            SmtpDeliveryException delivery = exception instanceof SmtpDeliveryException failure ? failure : null;
            String category = exception instanceof MailConfigurationException configuration
                    ? configuration.category
                    : delivery == null ? "CONFIGURATION" : delivery.category;
            String message = exception instanceof MailConfigurationException || delivery != null
                    ? exception.getMessage()
                    : "邮件投递准备失败";
            boolean retryable = delivery != null && delivery.retryable && attemptNo < task.getMaxAttempts();
            attempt.setStatus(delivery != null && delivery.unknown ? "UNKNOWN" : "FAILED");
            attempt.setCompletedTime(LocalDateTime.now());
            attempt.setErrorCategory(category);
            attempt.setErrorMessage(message);
            task.setStatus(retryable ? "RETRY_WAIT" : attempt.getStatus());
            task.setNextAttemptTime(retryable ? LocalDateTime.now().plusMinutes(1L << (attemptNo - 1)) : null);
            task.setCompletedTime(retryable ? null : LocalDateTime.now());
            task.setErrorCategory(category);
            task.setErrorMessage(message);
            log.warn("邮件投递失败: taskId={}, accountNumber={}, category={}, attempt={}", task.getId(), task.getAccountNumber(), category, attemptNo);
        }
        txService.finishAttempt(task, attempt);
    }

    private void testConnection(EmailAccountEntity account) {
        try (Transport transport = session(account).getTransport("smtp")) {
            transport.connect(account.getHost(), account.getPort(), account.getUsername(), sm4Helper.decrypt(account.getPasswordCipher()));
        } catch (MessagingException exception) {
            throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "SMTP 连接或认证失败");
        }
    }

    private void sendSmtp(EmailAccountEntity account, List<String> to, List<String> cc, List<String> bcc, String subject, String htmlBody, String textBody) {
        boolean sending = false;
        boolean accepted = false;
        int connectionReply = 0;
        Session session = session(account);
        try (Transport transport = session.getTransport("smtp")) {
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(account.getFromAddress(), account.getFromName(), java.nio.charset.StandardCharsets.UTF_8.name()));
            addRecipients(message, Message.RecipientType.TO, to);
            addRecipients(message, Message.RecipientType.CC, cc);
            addRecipients(message, Message.RecipientType.BCC, bcc);
            if (StringUtils.hasText(account.getReplyTo())) {
                message.setReplyTo(new Address[]{new InternetAddress(account.getReplyTo())});
            }
            message.setSubject(subject, java.nio.charset.StandardCharsets.UTF_8.name());
            MimeMultipart alternative = new MimeMultipart("alternative");
            if (StringUtils.hasText(textBody)) {
                MimeBodyPart plain = new MimeBodyPart();
                plain.setText(textBody, java.nio.charset.StandardCharsets.UTF_8.name());
                alternative.addBodyPart(plain);
            }
            MimeBodyPart html = new MimeBodyPart();
            html.setContent(htmlBody, "text/html; charset=UTF-8");
            alternative.addBodyPart(html);
            message.setContent(alternative);
            message.saveChanges();
            Address[] recipients = message.getAllRecipients();
            try {
                transport.connect(account.getHost(), account.getPort(), account.getUsername(), sm4Helper.decrypt(account.getPasswordCipher()));
            } catch (MessagingException failure) {
                // Angus 握手被拒时只抛普通异常，关闭连接前读取协议码，不解析或保存原始响应。
                if (transport instanceof SMTPTransport smtp) {
                    connectionReply = smtp.getLastReturnCode();
                }
                throw failure;
            }
            sending = true;
            transport.sendMessage(message, recipients);
            accepted = true;
        } catch (Exception exception) {
            // SMTP 已确认接收时，后续关闭连接失败不能推翻成功结果。
            if (!accepted) {
                throw SmtpDeliveryException.classify(exception, sending, connectionReply);
            }
        }
    }

    private Session session(EmailAccountEntity account) {
        Properties properties = new Properties();
        properties.put("mail.smtp.auth", "true");
        properties.put("mail.smtp.host", account.getHost());
        properties.put("mail.smtp.port", account.getPort().toString());
        properties.put("mail.smtp.connectiontimeout", account.getConnectionTimeoutMs().toString());
        properties.put("mail.smtp.timeout", account.getReadTimeoutMs().toString());
        properties.put("mail.smtp.writetimeout", account.getReadTimeoutMs().toString());
        if ("STARTTLS".equals(account.getSecurityMode())) {
            properties.put("mail.smtp.starttls.enable", "true");
            properties.put("mail.smtp.starttls.required", "true");
        }
        if ("SSL_TLS".equals(account.getSecurityMode())) {
            properties.put("mail.smtp.ssl.enable", "true");
        }
        return Session.getInstance(properties);
    }

    private EmailAccountEntity resolveManualAccount(Long id) {
        EmailAccountEntity account = id == null ? accountMapper.selectOne(new LambdaQueryWrapper<EmailAccountEntity>().eq(EmailAccountEntity::getDefaultAccount, true)) : txService.requireAccount(id);
        if (account == null) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "尚未配置全局默认发信账号");
        }
        if (!Boolean.TRUE.equals(account.getEnabled())) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "发信账号已停用");
        }
        if (id != null && !Boolean.TRUE.equals(account.getAllowManual())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "该账号不允许管理员手工选择");
        }
        return account;
    }

    private Map<String, Object> accountMap(EmailAccountEntity value) {
        return map("id", value.getId(), "number", value.getNumber(), "name", value.getName(), "host", value.getHost(), "port", value.getPort(), "securityMode", value.getSecurityMode(), "username", value.getUsername(), "passwordConfigured", StringUtils.hasText(value.getPasswordCipher()), "fromAddress", value.getFromAddress(), "fromName", value.getFromName(), "replyTo", value.getReplyTo(), "enabled", value.getEnabled(), "defaultAccount", value.getDefaultAccount(), "allowManual", value.getAllowManual(), "connectionTimeoutMs", value.getConnectionTimeoutMs(), "readTimeoutMs", value.getReadTimeoutMs(), "description", value.getDescription(), "version", value.getVersion(), "createTime", value.getCreateTime(), "updateTime", value.getUpdateTime());
    }

    private Map<String, Object> taskListMap(EmailTaskEntity value) {
        return map("id", value.getId(), "sourceTaskId", value.getSourceTaskId(), "sceneKey", value.getSceneKey(), "accountId", value.getAccountId(), "accountNumber", value.getAccountNumber(), "fromAddress", value.getFromAddress(), "fromName", value.getFromName(), "to", addresses(value.getToAddresses()), "subject", value.getSubject(), "sensitiveContent", Boolean.TRUE.equals(value.getSensitiveContent()), "status", value.getStatus(), "attemptCount", value.getAttemptCount(), "maxAttempts", value.getMaxAttempts(), "nextAttemptTime", value.getNextAttemptTime(), "completedTime", value.getCompletedTime(), "errorCategory", value.getErrorCategory(), "errorMessage", value.getErrorMessage(), "traceId", value.getTraceId(), "createUser", value.getCreateUser(), "createTime", value.getCreateTime(),
                "version", value.getVersion());
    }

    private Map<String, Object> attemptMap(EmailAttemptEntity value) {
        return map("id", value.getId(), "attemptNo", value.getAttemptNo(), "status", value.getStatus(), "startedTime", value.getStartedTime(), "completedTime", value.getCompletedTime(), "errorCategory", value.getErrorCategory(), "errorMessage", value.getErrorMessage(), "instanceId", value.getInstanceId(), "traceId", value.getTraceId());
    }

    private EmailTaskEntity copyTask(EmailTaskEntity source) {
        EmailTaskEntity task = new EmailTaskEntity();
        task.setSceneKey(source.getSceneKey());
        task.setAccountId(source.getAccountId());
        task.setAccountNumber(source.getAccountNumber());
        task.setFromAddress(source.getFromAddress());
        task.setFromName(source.getFromName());
        task.setToAddresses(source.getToAddresses());
        task.setCcAddresses(source.getCcAddresses());
        task.setBccAddresses(source.getBccAddresses());
        task.setSubject(source.getSubject());
        task.setHtmlBody(source.getHtmlBody());
        task.setTextBody(source.getTextBody());
        task.setStatus("PENDING");
        task.setAttemptCount(0);
        task.setMaxAttempts(source.getMaxAttempts());
        task.setNextAttemptTime(LocalDateTime.now());
        task.setTraceId(TraceIdUtil.getTraceId());
        return task;
    }

    private static void validateRecipientCount(List<?> to, List<?> cc, List<?> bcc) {
        int count = size(to) + size(cc) + size(bcc);
        if (count > 50) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单封邮件收件地址合计不能超过 50 个");
        }
    }

    private static int size(List<?> values) {
        return values == null ? 0 : values.size();
    }

    /** 收件人引用只提交用户 ID，邮箱在管理员命令的服务端边界内解析，避免列表接口泄露隐私字段。 */
    private List<String> resolveUserAddresses(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        List<Long> distinctIds = userIds.stream().distinct().toList();
        Map<Long, UserReference> users = userReferenceReader.requireEnabledByIds(distinctIds);
        List<String> addresses = new ArrayList<>(distinctIds.size());
        for (Long userId : distinctIds) {
            UserReference user = users.get(userId);
            if (!StringUtils.hasText(user.email())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "收件用户未配置邮箱: " + user.name());
            }
            addresses.add(user.email().trim());
        }
        return addresses;
    }

    private static void addRecipients(MimeMessage message, Message.RecipientType type, List<String> addresses) throws MessagingException {
        for (String address : addresses) {
            message.addRecipient(type, new InternetAddress(address, true));
        }
    }

    private String json(List<String> values) {
        try {
            return jsonMapper.writeValueAsString(values);
        } catch (JacksonException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "邮件地址序列化失败");
        }
    }

    private List<String> addresses(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return jsonMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JacksonException exception) {
            throw new IllegalStateException("邮件地址快照损坏", exception);
        }
    }

    private static Map<String, Object> map(Object... entries) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            result.put((String) entries[index], entries[index + 1]);
        }
        return result;
    }
    private static final class MailConfigurationException extends RuntimeException {
        private final String category;
        private MailConfigurationException(String category, String message) {
            super(message);
            this.category = category;
        }
    }
}
