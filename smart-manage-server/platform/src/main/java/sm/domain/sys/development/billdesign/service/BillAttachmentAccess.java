package sm.domain.sys.development.billdesign.service;

import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillAttachmentSpec;
import sm.system.exception.BizException;
import sm.system.resource.AttachmentResourceAccessPolicy;
import sm.system.resource.BusinessResourceAction;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowSubmission;

/** 使用服务端发布的对象键建立策略，当前选材和历史轮次分别授权。 */
@Component
@RequiredArgsConstructor
class BillAttachmentAccess {
    private final BillRuntimeReader reader;
    private final BillTableStore tables;
    private final BillAttachmentStore store;
    private final ObjectProvider<WorkflowSubmission> workflow;

    void requireUploadAllowed(String key) {
        requireSpec(key, null, true);
    }

    AttachmentResourceAccessPolicy policy(String key) {
        return new Policy(key);
    }

    private BillAttachmentSpec requireSpec(String key, Long id, boolean edit) {
        var access = reader.access(key, null, edit ? "save" : "detail");
        var spec = access.model().attachments();
        if (spec == null) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "该单据未启用附件");
        }
        if (id != null) {
            tables.requireAttachmentAccess(access.model(), access.orgId(), access.userId(), id, edit);
        }
        return spec;
    }

    private static long billId(String resourceId) {
        try {
            long id = Long.parseLong(resourceId);
            if (id > 0 && Long.toString(id).equals(resourceId)) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // 正式归属只能使用规范十进制主键。
        }
        throw new BizException(ResultEnum.PERMISSION_ERROR, "附件所属单据标识无效");
    }

    @RequiredArgsConstructor
    private final class Policy implements AttachmentResourceAccessPolicy {
        private final String key;

        @Override
        public void requireAllowed(String resourceId, BusinessResourceAction action) {
            if (action != BusinessResourceAction.READ) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "请通过保存或提交单据确认附件");
            }
            requireSpec(key, billId(resourceId), false);
        }

        @Override
        public void requireAttachmentAllowed(String resourceId, Long attachmentId, BusinessResourceAction action) {
            long id = billId(resourceId);
            if (attachmentId == null) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "缺少附件标识");
            }
            if (action == BusinessResourceAction.READ) {
                // 下线后仍可按实际引用该件的审批轮次读取，不能借其他轮次或单据详情浏览已移除的附件。
                var instances = store.rounds(key, id, attachmentId);
                if (!instances.isEmpty()) {
                    var history = workflow.getIfAvailable();
                    if (history != null && history.canReadAny(key, id, instances)) {
                        return;
                    }
                }
                requireSpec(key, id, false);
            } else {
                // 先锁定主单再看留档，避免同时发生提交和备注更新、删除。
                var spec = requireSpec(key, id, true);
                if (!store.rounds(key, id, attachmentId).isEmpty()) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "历史轮次已引用该附件，只能从当前单据移除，不能修改备注或删除原件");
                }
                if (action != BusinessResourceAction.DELETE && !(action == BusinessResourceAction.ATTACH && spec.allowRemark())) {
                    throw new BizException(ResultEnum.PERMISSION_ERROR, "该单据不允许修改附件备注");
                }
            }
            if (!store.selected(key, id).contains(attachmentId)) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权访问该附件");
            }
        }

        @Override
        public Set<Long> selectedAttachmentIds(String resourceId) {
            return store.selected(key, billId(resourceId));
        }

        @Override
        public void removeAttachmentSelection(String resourceId, Long attachmentId) {
            store.remove(key, billId(resourceId), attachmentId);
        }
    }
}
