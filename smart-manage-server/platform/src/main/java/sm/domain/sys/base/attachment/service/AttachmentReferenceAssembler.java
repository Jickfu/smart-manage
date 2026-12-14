package sm.domain.sys.base.attachment.service;

import java.time.format.DateTimeFormatter;

import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;

/** 上传与查询复用相同的附件公开字段。 */
final class AttachmentReferenceAssembler {
    private AttachmentReferenceAssembler() {
    }

    static AttachmentReference from(AttachmentEntity entity) {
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
