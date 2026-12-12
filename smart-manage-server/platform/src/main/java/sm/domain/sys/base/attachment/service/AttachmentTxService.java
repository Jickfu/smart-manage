package sm.domain.sys.base.attachment.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.model.entity.BizAttachmentEntity;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.ResultEnum;

/**
 * 附件事务服务 —— 独立附件命令的事务入口
 *
 * @author Chekfu
 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class AttachmentTxService {
    private final AttachmentMapper mapper;
    private final BizAttachmentMapper bizMapper;
    private final AttachmentWriter writer;
    private final BusinessResourceRegistry resourceRegistry;

    /** 在对象已经写入后，以短事务保存附件元数据和临时业务映射。 */
    public AttachmentReference persistUpload(String originalName, String objectKey, long fileSize, String mimeType,
            String fileExt, String storageType, String sha256, String bizType, int tempExpireHours) {
        boolean isTemp = bizType != null && !bizType.isBlank();
        AttachmentEntity entity = new AttachmentEntity();
        entity.setOriginalName(originalName);
        entity.setObjectKey(objectKey);
        entity.setFileSize(fileSize);
        entity.setMimeType(mimeType);
        entity.setFileExt(fileExt);
        entity.setStorageType(storageType);
        entity.setStatus(isTemp ? "TEMP" : "ACTIVE");
        entity.setUploadSessionId(isTemp ? UUID.randomUUID().toString() : null);
        entity.setExpiresAt(isTemp ? LocalDateTime.now().plusHours(tempExpireHours) : null);
        entity.setSha256(sha256);
        if (mapper.insert(entity) != 1) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
        }
        if (isTemp) {
            BizAttachmentEntity biz = new BizAttachmentEntity();
            biz.setBizType(bizType);
            biz.setBizId(null);
            biz.setAttachmentId(entity.getId());
            biz.setSort(0);
            if (bizMapper.insert(biz) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "聚合明细写入失败");
            }
            AttachmentReference attachment = assembleAttachmentReference(entity);
            attachment.setBusinessAttachmentId(biz.getId());
            return attachment;
        }
        return assembleAttachmentReference(entity);
    }

    public void promote(AttachmentPromoteCommand command) {
        resourceRegistry.requireAllowed(command.getBizType(), command.getBizId(), BusinessResourceAction.ATTACH);
        writer.promote(command);
    }

    public AttachmentDeletionTarget markPendingDelete(Long id) {
        return writer.markPendingDelete(id, null);
    }

    public AttachmentDeletionTarget markPendingDelete(Long id, String expectedStatus) {
        if ("ACTIVE".equals(expectedStatus)) {
            BizAttachmentEntity mapping = bizMapper.selectOne(new LambdaQueryWrapper<BizAttachmentEntity>()
                    .eq(BizAttachmentEntity::getAttachmentId, id));
            if (mapping == null) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "附件缺少业务资源归属");
            }
            resourceRegistry.requireAllowed(mapping.getBizType(), mapping.getBizId(), BusinessResourceAction.DELETE);
        }
        return writer.markPendingDelete(id, expectedStatus);
    }

    public AttachmentDeletionTarget markForCleanup(Long id) {
        return writer.markForCleanup(id);
    }

    /** 对象已确认删除后，以独立短事务推进最终状态，避免复用已经提交的外层事务资源。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void markDeleted(Long id) {
        AttachmentEntity entity = mapper.selectForUpdate(id);
        if (entity == null || "DELETED".equals(entity.getStatus())) {
            return;
        }
        if (!"PENDING_DELETE".equals(entity.getStatus())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "附件删除状态已变化");
        }
        entity.setStatus("DELETED");
        if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "附件删除状态更新失败");
        }
    }

    /** 更新附件在当前业务资源中的备注。 */
    public void updateRemark(Long businessAttachmentId, Long attachmentId, String remark, String expectedStatus) {
        BizAttachmentEntity mapping = bizMapper.selectById(businessAttachmentId);
        if (mapping == null || !attachmentId.equals(mapping.getAttachmentId())) {
            throw new BizException(ResultEnum.NOT_FOUND, "附件缺少业务资源归属");
        }
        // ACTIVE 不能改绑。先按映射锁定业务行并授权，再锁附件复核状态，和主单据命令使用相同锁序。
        if ("ACTIVE".equals(expectedStatus)) {
            resourceRegistry.requireAllowed(mapping.getBizType(), mapping.getBizId(), BusinessResourceAction.ATTACH);
        }
        writer.lockAttachment(attachmentId, expectedStatus);
        mapping.setRemark(remark == null || remark.isBlank() ? null : remark.trim());
        if (bizMapper.updateById(mapping) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "附件备注已被其他操作修改");
        }
    }

    private AttachmentReference assembleAttachmentReference(AttachmentEntity entity) {
        AttachmentReference vo = new AttachmentReference();
        vo.setId(entity.getId());
        vo.setOriginalName(entity.getOriginalName());
        vo.setFileSize(entity.getFileSize());
        vo.setMimeType(entity.getMimeType());
        vo.setFileExt(entity.getFileExt());
        vo.setIsTemp("TEMP".equals(entity.getStatus()));
        vo.setUploadSessionId(entity.getUploadSessionId());
        vo.setUploaderId(entity.getCreateUser());
        if (entity.getCreateTime() != null) {
            vo.setCreateTime(entity.getCreateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        }
        return vo;
    }

}

record AttachmentDeletionTarget(Long attachmentId, String storageType, String objectKey) {
}
