package sm.domain.sys.message.email.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.user.contract.EmailCodeStateReader;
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
import sm.domain.sys.message.email.model.form.EmailRetryForm;
import sm.domain.sys.message.email.model.form.RecordListForm;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;
import sm.system.security.crypto.Sm4Cipher;
import sm.system.storage.StorageDigestUtil;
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
            "id", ListQueryUtil.longNumber(EmailTaskEntity::getId, false),
            "sourceTaskId", ListQueryUtil.longNumber(EmailTaskEntity::getSourceTaskId, false),
            "sceneKey", ListQueryUtil.string(EmailTaskEntity::getSceneKey, false),
            "completedTime", ListQueryUtil.dateTime(EmailTaskEntity::getCompletedTime, true),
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
    private final CurrentUserContext currentUserContext;
    private final EmailCodeStateReader emailCodeStateReader;
    @Value("${smart-manage.system.runtime.instance-id:unknown}")
    private String instanceId;

    @AdministratorOnly
    public PageData<Map<String, Object>> accountList(AccountListForm form) {
        LambdaQueryWrapper<EmailAccountEntity> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(form.getKeyword())) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().trim());
            query.and(wrapper -> wrapper.like(EmailAccountEntity::getNumber, keyword).or().like(EmailAccountEntity::getName, keyword));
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
                sendSmtp(account, null, List.of(form.recipient().trim()), List.of(), List.of(), "Smart Manage 邮件配置测试", "<p>这是一封来自 Smart Manage 的 SMTP 配置测试邮件。</p>", "这是一封来自 Smart Manage 的 SMTP 配置测试邮件。");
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
        String key = requestKey("compose", form.requestId());
        List<Long> toIds = distinctUserIds(form.toUserIds());
        List<Long> ccIds = distinctUserIds(form.ccUserIds());
        List<Long> bccIds = distinctUserIds(form.bccUserIds());
        // 摘要仅使用提交时的输入，不依赖可能变更的默认发信账号和用户邮箱。重试时仍走管理员鉴权。
        String digest = requestDigest(form.accountId(), toIds, ccIds, bccIds, form.subject().trim(), form.htmlBody(), form.textBody());
        Long existingId = txService.receipt(key, digest);
        if (existingId != null) {
            return existingId;
        }
        EmailHtmlPolicy.validate(form.htmlBody());
        EmailAccountEntity account = resolveManualAccount(form.accountId());
        List<String> to = resolveUserAddresses(toIds);
        List<String> cc = resolveUserAddresses(ccIds);
        List<String> bcc = resolveUserAddresses(bccIds);
        // 跨组重复不能替用户决定公开还是密送，统一拒绝且不回显邮箱。
        Set<String> recipients = new HashSet<>(to);
        recipients.addAll(cc);
        recipients.addAll(bcc);
        if (recipients.size() != to.size() + cc.size() + bcc.size()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "收件、抄送和密送之间存在重复邮箱，请调整收件人");
        }
        validateRecipientCount(to, cc, bcc);
        EmailTaskEntity task = new EmailTaskEntity();
        task.setSceneKey("admin.manual");
        task.setIdempotencyKey(key);
        task.setRequestDigest(digest);
        task.setSensitiveContent(false);
        EmailTxService.setSender(task, account);
        task.setToAddresses(json(to));
        task.setCcAddresses(json(cc));
        task.setBccAddresses(json(bcc));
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

    @AdministratorOnly
    public Long composeReceipt(UUID requestId) {
        return findReceipt(requestKey("compose", requestId), null);
    }

    @AdministratorOnly
    public Long retryReceipt(EmailRetryForm form) {
        return findReceipt(requestKey("retry", form.requestId()), form.id());
    }

    private Long findReceipt(String key, Long sourceId) {
        // 查询结果为空仅表示本快照尚不可见；客户端只能沿用原请求号核对或重试。
        EmailTaskEntity task = taskMapper.selectOne(new LambdaQueryWrapper<EmailTaskEntity>()
                .select(EmailTaskEntity::getId)
                .eq(EmailTaskEntity::getIdempotencyKey, key)
                .isNotNull(EmailTaskEntity::getRequestDigest)
                .eq(sourceId != null, EmailTaskEntity::getSourceTaskId, sourceId));
        return task == null ? null : task.getId();
    }

    private String requestKey(String action, UUID requestId) {
        return "admin." + action + ":" + currentUserContext.getUserId() + ":" + requestId;
    }

    private String requestDigest(Object... parameters) {
        return HexFormat.of().formatHex(StorageDigestUtil.newSha256().digest(jsonMapper.writeValueAsBytes(parameters)));
    }

    /** 系统场景邮件只使用启用的全局默认账号，并以调用方提供的稳定键保证任务幂等。 */
    @Override
    public Long enqueue(EmailNotificationCommand command) {
        if (command == null || !StringUtils.hasText(command.sceneKey())
                || !StringUtils.hasText(command.idempotencyKey())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统邮件场景和幂等键不能为空");
        }
        if (command.recipientUserIds() == null || command.recipientUserIds().isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统邮件接收人不能为空");
        }
        EmailTaskEntity task = newNotification(command.sceneKey(), command.idempotencyKey(), command.subject(), command.htmlBody());
        List<String> addresses = resolveUserAddresses(distinctUserIds(command.recipientUserIds()));
        validateRecipientCount(addresses, List.of(), List.of());
        task.setToAddresses(json(addresses));
        task.setHtmlBody(command.htmlBody());
        task.setTextBody(command.textBody());
        task.setSensitiveContent(false);
        return txService.insertTask(task);
    }

    @Override
    public Long enqueueSensitive(SensitiveEmailNotificationCommand command) {
        if (command == null || !StringUtils.hasText(command.sceneKey())
                || !StringUtils.hasText(command.idempotencyKey())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "敏感邮件场景和幂等键不能为空");
        }
        if (command.recipientAddresses() == null || command.recipientAddresses().size() != 1
                || !StringUtils.hasText(command.recipientAddresses().getFirst())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "验证码邮件必须指定唯一的收件人");
        }
        if (command.validUntil() == null || !StringUtils.hasText(command.issuanceScope())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "验证码签发范围和失效时间不能为空");
        }
        EmailTaskEntity task = newNotification(command.sceneKey(), command.idempotencyKey(), command.subject(), command.htmlBody());
        task.setToAddresses(json(command.recipientAddresses().stream().map(String::trim).toList()));
        task.setHtmlBody("");
        task.setValidUntil(command.validUntil());
        task.setIssuanceScope(command.issuanceScope());
        task.setSensitiveContent(true);
        task.setHtmlBodyCipher(sm4Helper.encrypt(command.htmlBody()));
        task.setTextBodyCipher(StringUtils.hasText(command.textBody()) ? sm4Helper.encrypt(command.textBody()) : null);
        return txService.insertTask(task);
    }

    /** 只初始化公共投递信息，敏感邮件的正文不能进入明文字段。 */
    private EmailTaskEntity newNotification(String sceneKey, String idempotencyKey, String subject, String htmlBody) {
        EmailHtmlPolicy.validate(htmlBody);
        EmailTaskEntity task = new EmailTaskEntity();
        task.setSceneKey(sceneKey.trim());
        task.setIdempotencyKey(idempotencyKey.trim());
        EmailTxService.setSender(task, resolveManualAccount(null));
        task.setCcAddresses("[]");
        task.setBccAddresses("[]");
        task.setSubject(subject.trim());
        task.setStatus("PENDING");
        task.setAttemptCount(0);
        task.setMaxAttempts(3);
        task.setNextAttemptTime(LocalDateTime.now());
        task.setTraceId(TraceIdUtil.getTraceId());
        return task;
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
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().trim());
            query.and(wrapper -> wrapper.like(EmailTaskEntity::getSubject, keyword).or().like(EmailTaskEntity::getToAddresses, keyword));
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
    public Long retry(EmailRetryForm form) {
        String key = requestKey("retry", form.requestId());
        String digest = requestDigest(form.id());
        Long existingId = txService.receipt(key, digest);
        if (existingId != null) {
            return existingId;
        }
        EmailTaskEntity source = txService.requireTask(form.id());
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
        EmailTaskEntity task = copyTask(source, account);
        task.setSourceTaskId(source.getId());
        task.setIdempotencyKey(key);
        task.setRequestDigest(digest);
        task.setSensitiveContent(false);
        return txService.insertTask(task);
    }

    @BizLog("取消邮件发送")
    @AdministratorOnly
    public void cancel(Long id, Integer version) {
        txService.cancel(id, version);
    }

    /** Quartz 集群任务入口；任务领取 SQL 使用 SKIP LOCKED，确保多实例不会正常重复领取。 */
    public int dispatchPending(int batchSize) {
        // 原子脚本等外层事务可能在 SMTP 接收邮件后回滚领取，造成重复投递。
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "邮件派发不能在已有事务中执行");
        }
        int safeBatchSize = Math.max(1, Math.min(batchSize, 100));
        txService.cancelExpired();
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
            dispatch(delivery.task(), delivery.attempt(), delivery.account());
            claimed++;
        }
        return claimed;
    }

    private void dispatch(EmailTaskEntity task, EmailAttemptEntity attempt, EmailAccountEntity account) {
        try {
            if (!Boolean.TRUE.equals(account.getEnabled())) {
                throw new MailConfigurationException("ACCOUNT_DISABLED", "发信账号已停用");
            }
            List<String> to = addresses(task.getToAddresses());
            checkCode(task, to);
            String htmlBody = Boolean.TRUE.equals(task.getSensitiveContent())
                    ? sm4Helper.decrypt(task.getHtmlBodyCipher())
                    : task.getHtmlBody();
            String textBody = Boolean.TRUE.equals(task.getSensitiveContent()) && StringUtils.hasText(task.getTextBodyCipher())
                    ? sm4Helper.decrypt(task.getTextBodyCipher())
                    : task.getTextBody();
            sendSmtp(account, task, to, addresses(task.getCcAddresses()), addresses(task.getBccAddresses()), task.getSubject(), htmlBody, textBody);
            LocalDateTime completed = LocalDateTime.now();
            attempt.setStatus("SUCCESS");
            attempt.setCompletedTime(completed);
            task.setStatus("SUCCESS");
            task.setCompletedTime(completed);
            task.setErrorCategory(null);
            task.setErrorMessage(null);
        } catch (Exception exception) {
            switch (exception) {
                case SmtpDeliveryException failure -> finishFailure(task, attempt, failure.unknown ? "UNKNOWN" : "FAILED",
                        failure.category, failure.getMessage(), failure.retryable);
                case CodeDeliveryException failure -> finishFailure(task, attempt, failure.retryable ? "FAILED" : "CANCELLED",
                        failure.category, failure.getMessage(), failure.retryable);
                case MailConfigurationException failure -> finishFailure(task, attempt, "FAILED", failure.category, failure.getMessage(), false);
                default -> finishFailure(task, attempt, "FAILED", "CONFIGURATION", "邮件投递准备失败", false);
            }
        }
        txService.finishAttempt(task, attempt);
    }

    private static void finishFailure(EmailTaskEntity task, EmailAttemptEntity attempt, String status,
            String category, String message, boolean retryable) {
        int attemptNo = attempt.getAttemptNo();
        LocalDateTime completed = LocalDateTime.now();
        LocalDateTime nextAttempt = retryable && attemptNo < task.getMaxAttempts()
                ? completed.plusMinutes(1L << (attemptNo - 1))
                : null;
        attempt.setStatus(status);
        attempt.setCompletedTime(completed);
        attempt.setErrorCategory(category);
        attempt.setErrorMessage(message);
        if (nextAttempt != null && task.getValidUntil() != null && !nextAttempt.isBefore(task.getValidUntil())) {
            // 保留真实尝试的失败原因，任务则直接取消，不再保留一封注定失效的验证码邮件。
            task.setStatus("CANCELLED");
            task.setErrorCategory("CODE_RETRY_EXPIRED");
            task.setErrorMessage("下次重试将超出验证码有效期，取消投递");
            nextAttempt = null;
        } else {
            task.setStatus(nextAttempt != null ? "RETRY_WAIT" : status);
            task.setErrorCategory(category);
            task.setErrorMessage(message);
        }
        task.setNextAttemptTime(nextAttempt);
        task.setCompletedTime(nextAttempt == null ? completed : null);
        if (!"CANCELLED".equals(status)) {
            log.warn("邮件投递失败: taskId={}, accountNumber={}, category={}, attempt={}", task.getId(), task.getAccountNumber(), category, attemptNo);
        }
    }

    private void checkCode(EmailTaskEntity task, List<String> to) {
        if (task == null || !Boolean.TRUE.equals(task.getSensitiveContent())) {
            return;
        }
        if (task.getValidUntil() == null || !task.getValidUntil().isAfter(LocalDateTime.now())) {
            throw new CodeDeliveryException("CODE_EXPIRED", "验证码已过期，取消投递", false);
        }
        boolean current;
        try {
            current = emailCodeStateReader.isCurrent(task.getIssuanceScope(), to.getFirst(), task.getIdempotencyKey());
        } catch (RuntimeException unavailable) {
            // 状态服务故障不等同于验证码已经失效；等待下一次有限重试。
            throw new CodeDeliveryException("CODE_STATE_UNAVAILABLE", "暂时无法确认验证码状态", true);
        }
        if (!current) {
            throw new CodeDeliveryException("CODE_INACTIVE", "验证码已失效，取消投递", false);
        }
        if (!task.getValidUntil().isAfter(LocalDateTime.now())) {
            throw new CodeDeliveryException("CODE_EXPIRED", "验证码已过期，取消投递", false);
        }
    }

    private void testConnection(EmailAccountEntity account) {
        try (Transport transport = session(account).getTransport("smtp")) {
            transport.connect(account.getHost(), account.getPort(), account.getUsername(), sm4Helper.decrypt(account.getPasswordCipher()));
        } catch (MessagingException exception) {
            throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "SMTP 连接或认证失败");
        }
    }

    private void sendSmtp(EmailAccountEntity account, EmailTaskEntity task, List<String> to, List<String> cc, List<String> bcc, String subject, String htmlBody, String textBody) {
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
            // 连接和认证可能耗时较长。交付报文前再次校验，SMTP 接收后已无法撤回。
            checkCode(task, to);
            sending = true;
            transport.sendMessage(message, recipients);
            accepted = true;
        } catch (CodeDeliveryException exception) {
            throw exception;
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

    private EmailTaskEntity copyTask(EmailTaskEntity source, EmailAccountEntity account) {
        EmailTaskEntity task = new EmailTaskEntity();
        task.setSceneKey(source.getSceneKey());
        EmailTxService.setSender(task, account);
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

    private static List<Long> distinctUserIds(List<Long> userIds) {
        return userIds == null ? List.of() : userIds.stream().distinct().toList();
    }

    /** 收件人引用只提交用户 ID，邮箱在管理员命令的服务端边界内解析，避免列表接口泄露隐私字段。 */
    private List<String> resolveUserAddresses(List<Long> distinctIds) {
        if (distinctIds.isEmpty()) {
            return List.of();
        }
        Map<Long, UserReference> users = userReferenceReader.requireEnabledByIds(distinctIds);
        List<String> addresses = new ArrayList<>(distinctIds.size());
        for (Long userId : distinctIds) {
            UserReference user = users.get(userId);
            if (!StringUtils.hasText(user.email())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "收件用户未配置邮箱: " + user.name());
            }
            addresses.add(user.email().trim().toLowerCase(Locale.ROOT));
        }
        return addresses.stream().distinct().toList();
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
    private static final class CodeDeliveryException extends RuntimeException {
        private final String category;
        private final boolean retryable;

        private CodeDeliveryException(String category, String message, boolean retryable) {
            super(message);
            this.category = category;
            this.retryable = retryable;
        }
    }

    private static final class MailConfigurationException extends RuntimeException {
        private final String category;
        private MailConfigurationException(String category, String message) {
            super(message);
            this.category = category;
        }
    }
}
