package sm.system.resource;

import java.util.Set;

/** 有独立附件版本或历史轮次的业务按附件 ID 进一步限定读取及变更范围。 */
public interface AttachmentResourceAccessPolicy extends BusinessResourceAccessPolicy {
    void requireAttachmentAllowed(String resourceId, Long attachmentId, BusinessResourceAction action);

    /** 普通附件列表只能返回当前选中的材料，历史轮次由业务快照呈现。 */
    Set<Long> selectedAttachmentIds(String resourceId);

    /** 独立删除正式附件时，在已授权并锁定主单的原事务中移除当前选择，历史快照保持不变。 */
    void removeAttachmentSelection(String resourceId, Long attachmentId);
}
