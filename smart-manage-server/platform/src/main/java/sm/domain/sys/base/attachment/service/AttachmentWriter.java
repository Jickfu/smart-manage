package sm.domain.sys.base.attachment.service;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.model.entity.BizAttachmentEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 与主单据共用调用方事务，附件行锁必须先于业务映射读写。 */
@Component
@RequiredArgsConstructor
@Slf4j
class AttachmentWriter {
    private final AttachmentMapper mapper;
    private final BizAttachmentMapper bizMapper;

    void promote(AttachmentPromoteCommand command) {
        // 多个附件按相同顺序加锁，等待后重新核对归属，禁止覆盖其他单据的确认结果。
        for (Long attachmentId : command.getAttachmentIds().stream().sorted().toList()) {
            AttachmentEntity entity = lockAttachment(attachmentId, null);
            boolean temporary = "TEMP".equals(entity.getStatus());
            if (!temporary && !"ACTIVE".equals(entity.getStatus())) {
                throw new BizException(ResultEnum.NOT_FOUND, "附件不可用: " + attachmentId);
            }
            BizAttachmentEntity mapping = bizMapper.selectOne(new LambdaQueryWrapper<BizAttachmentEntity>()
                    .eq(BizAttachmentEntity::getAttachmentId, attachmentId));
            if (mapping == null || !command.getBizType().equals(mapping.getBizType())) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "附件业务资源类型不匹配");
            }
            if (!temporary) {
                if (!command.getBizId().equals(mapping.getBizId())) {
                    throw new BizException(ResultEnum.PERMISSION_ERROR, "已确认附件不能绑定到其他业务单据");
                }
                continue;
            }
            if (mapping.getBizId() != null) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "临时附件已绑定业务单据");
            }
            if (entity.getExpiresAt() == null || !entity.getExpiresAt().isAfter(LocalDateTime.now())) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "临时附件已过期");
            }
            entity.setStatus("ACTIVE");
            entity.setExpiresAt(null);
            entity.setUploadSessionId(null);
            mapping.setBizId(command.getBizId());
            if (mapper.updateById(entity) != 1 || bizMapper.updateById(mapping) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "附件归属写入失败");
            }
        }
        log.info("附件提升: ids={}, bizType={}, bizId={}",
                command.getAttachmentIds(), command.getBizType(), command.getBizId());
    }

    AttachmentEntity lockAttachment(Long id, String expectedStatus) {
        AttachmentEntity entity = mapper.selectForUpdate(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "附件不存在：" + id);
        }
        // 外层授权依赖 TEMP / ACTIVE 状态，等待锁期间发生变化必须重新授权。
        if (expectedStatus != null && !expectedStatus.equals(entity.getStatus())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "附件状态已变化");
        }
        // 临时备注和本人删除等候行锁时也可能跨过有效期，过期后仅允许清理任务回收。
        if ("TEMP".equals(expectedStatus) && (entity.getExpiresAt() == null || !entity.getExpiresAt().isAfter(LocalDateTime.now()))) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "临时附件已过期");
        }
        return entity;
    }

    AttachmentDeletionTarget markForCleanup(Long id) {
        AttachmentEntity entity = lockAttachment(id, null);
        boolean expired = "TEMP".equals(entity.getStatus()) && entity.getExpiresAt() != null
                && !entity.getExpiresAt().isAfter(LocalDateTime.now());
        if (!expired && !"PENDING_DELETE".equals(entity.getStatus())) {
            return null;
        }
        return markPendingDelete(entity);
    }

    AttachmentDeletionTarget markPendingDelete(Long id, String expectedStatus) {
        return markPendingDelete(lockAttachment(id, expectedStatus));
    }

    private AttachmentDeletionTarget markPendingDelete(AttachmentEntity entity) {
        Long id = entity.getId();
        if (!"DELETED".equals(entity.getStatus()) && !"PENDING_DELETE".equals(entity.getStatus())) {
            bizMapper.delete(new LambdaQueryWrapper<BizAttachmentEntity>()
                    .eq(BizAttachmentEntity::getAttachmentId, id));
            entity.setStatus("PENDING_DELETE");
            if (mapper.updateById(entity) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "数据已被其他用户修改");
            }
        }
        return new AttachmentDeletionTarget(id, entity.getStorageType(), entity.getObjectKey());
    }
}
