package sm.system.resource;

import java.util.Set;

/** 有独立附件版本或历史轮次的业务按附件 ID 进一步限定读取及变更范围。 */
public interface AttachmentResourceAccessPolicy extends BusinessResourceAccessPolicy {
    void requireAttachmentAllowed(String resourceId, Long attachmentId, BusinessResourceAction action);

    /** 普通附件列表只能返回当前选中的材料，历史轮次由业务快照呈现。 */
    Set<Long> selectedAttachmentIds(String resourceId);
}
