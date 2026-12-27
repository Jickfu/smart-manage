package sm.domain.sys.message.inbox.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.message.inbox.contract.InboxNotificationCommand;
import sm.domain.sys.message.inbox.mapper.InboxMessageMapper;
import sm.domain.sys.message.inbox.mapper.InboxRecipientMapper;
import sm.domain.sys.message.inbox.model.entity.InboxMessageEntity;
import sm.domain.sys.message.inbox.model.form.InboxMessageSaveForm;
import sm.domain.sys.message.inbox.model.form.InboxReceiptKeyForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class InboxMessageTxService {
    private final InboxMessageMapper messageMapper;
    private final InboxRecipientMapper recipientMapper;
    private final UserReferenceReader userReferenceReader;
    private final CurrentUserContext currentUserContext;

    Long save(InboxMessageSaveForm form) {
        InboxMessageEntity entity;
        if (form.getId() == null) {
            entity = new InboxMessageEntity();
            entity.setSceneKey("admin.broadcast");
            entity.setIdempotencyKey("admin.broadcast:" + UUID.randomUUID());
            entity.setStatus("DRAFT");
            entity.setDrafterName(currentUserContext.getUsernameOrDefault(null));
            entity.setAudienceType("ALL_ENABLED_USERS");
            entity.setRecipientCount(0L);
            entity.setAttemptCount(0);
        } else {
            entity = requireBroadcast(form.getId());
            requireVersion(entity, form.getVersion());
            if (!"DRAFT".equals(entity.getStatus())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "只有草稿消息可以编辑");
            }
        }
        entity.setTitle(form.getTitle().trim());
        entity.setContent(form.getContent().trim());
        entity.setLevel(form.getLevel());
        entity.setExpireTime(form.getExpireTime());
        int changed = form.getId() == null ? messageMapper.insert(entity) : messageMapper.updateById(entity);
        if (changed != 1) {
            conflict();
        }
        return entity.getId();
    }

    void queuePublish(Long id, Integer version) {
        InboxMessageEntity entity = requireBroadcast(id);
        requireVersion(entity, version);
        if (!"DRAFT".equals(entity.getStatus())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "只有草稿消息可以发布");
        }
        if (!entity.getExpireTime().isAfter(LocalDateTime.now())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "消息已过期，请修改失效时间后再发布");
        }
        // 拟稿和发布可由不同账号完成，首次入队才确认发布人，调度重试不改写其身份。
        entity.setSenderUserId(currentUserContext.getUserId());
        entity.setSenderName(currentUserContext.getUsernameOrDefault("administrator"));
        entity.setStatus("PENDING");
        if (messageMapper.updateById(entity) != 1) {
            conflict();
        }
    }

    void retry(Long id, Integer version) {
        InboxMessageEntity entity = requireBroadcast(id);
        requireVersion(entity, version);
        if (!"FAILED".equals(entity.getStatus())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "只有发布失败的消息可以重试");
        }
        if (!entity.getExpireTime().isAfter(LocalDateTime.now())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "消息已过期，不能重试发布");
        }
        entity.setStatus("PENDING");
        entity.setErrorMessage(null);
        if (messageMapper.updateById(entity) != 1) {
            conflict();
        }
    }

    /** 收件快照与发布完成在同一事务提交，用户不会看到半生成的广播。 */
    void distribute(Long messageId, int attemptCount) {
        InboxMessageEntity entity = requireBroadcast(messageId);
        // 领取超时后同一消息可能已交给其他实例，迟到的任务不能写收件快照或覆盖新状态。
        if (!"PUBLISHING".equals(entity.getStatus()) || entity.getAttemptCount() != attemptCount) {
            return;
        }
        LocalDateTime publishTime = LocalDateTime.now();
        if (!entity.getExpireTime().isAfter(publishTime)) {
            messageMapper.markFailed(messageId, attemptCount, "公告在派发前已过期，请重新拟稿");
            return;
        }
        int recipientCount = recipientMapper.insertEnabledRecipients(messageId, publishTime);
        if (messageMapper.completePublish(messageId, attemptCount, publishTime, recipientCount) != 1) {
            throw new IllegalStateException("站内消息发布状态已变化");
        }
    }

    void markFailed(Long messageId, int attemptCount, String errorMessage) {
        messageMapper.markFailed(messageId, attemptCount, errorMessage);
    }

    void updateReadStatus(Long userId, List<InboxReceiptKeyForm> receipts, boolean readStatus) {
        // SQL 的元组 IN 会合并相同的收件键，命令的影响行数也必须基于唯一键核对。
        List<InboxReceiptKeyForm> distinctReceipts = receipts.stream().distinct().toList();
        int changed = recipientMapper.updateReadStatus(userId, distinctReceipts, readStatus,
                readStatus ? LocalDateTime.now() : null);
        if (changed != distinctReceipts.size()) {
            throw new BizException(ResultEnum.NOT_FOUND, "部分消息不存在、已过期或不属于当前用户，请刷新后重试");
        }
    }

    void markAllRead(Long userId, LocalDateTime beginTime) {
        recipientMapper.markAllRead(userId, beginTime, LocalDateTime.now());
    }

    Long publishSystem(InboxNotificationCommand command, List<Long> distinctUserIds) {
        userReferenceReader.requireEnabledByIds(distinctUserIds);
        InboxMessageEntity entity = new InboxMessageEntity();
        LocalDateTime publishTime = LocalDateTime.now();
        entity.setSceneKey(command.sceneKey().trim());
        entity.setIdempotencyKey(command.idempotencyKey().trim());
        entity.setTitle(command.title().trim());
        entity.setContent(command.content().trim());
        entity.setLevel(command.level());
        entity.setStatus("PUBLISHED");
        entity.setSenderName("系统通知");
        entity.setAudienceType("USERS");
        entity.setRecipientCount((long) distinctUserIds.size());
        entity.setPublishTime(publishTime);
        entity.setExpireTime(command.expireTime());
        entity.setResourceType(trim(command.resourceType()));
        entity.setResourceId(trim(command.resourceId()));
        entity.setActionCode(trim(command.actionCode()));
        entity.setActionPayload(trim(command.actionPayload()));
        if (messageMapper.insertNotification(entity) != 1) {
            // 冲突时另发查询读取并发提交的原消息，不能用本次发布时间重复创建收件记录。
            InboxMessageEntity existing = messageMapper.selectOne(new LambdaQueryWrapper<InboxMessageEntity>()
                    .select(InboxMessageEntity::getId)
                    .eq(InboxMessageEntity::getSceneKey, entity.getSceneKey())
                    .eq(InboxMessageEntity::getIdempotencyKey, entity.getIdempotencyKey()));
            if (existing == null) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "读取已有站内通知失败");
            }
            return existing.getId();
        }
        int inserted = recipientMapper.insertSelectedRecipients(entity.getId(), publishTime, distinctUserIds);
        if (inserted != distinctUserIds.size()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "站内通知包含不存在或已停用的接收用户");
        }
        return entity.getId();
    }

    private InboxMessageEntity requireBroadcast(Long id) {
        InboxMessageEntity entity = messageMapper.selectBroadcastById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "站内消息不存在");
        }
        return entity;
    }

    private static void requireVersion(InboxMessageEntity entity, Integer version) {
        if (!Objects.equals(entity.getVersion(), version)) {
            conflict();
        }
    }

    private static String trim(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private static void conflict() {
        throw new BizException(ResultEnum.DATA_CONFLICT, "数据已被其他用户修改，请刷新后重试");
    }
}
