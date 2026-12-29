package sm.domain.demo.office.leave.service;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.common.OfficeWorkflow;
import sm.domain.demo.office.leave.converter.LeaveConverter;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentSnapshotMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentEntryEntity;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentSnapshotEntity;
import sm.domain.demo.office.leave.model.form.LeaveDeleteForm;
import sm.domain.demo.office.leave.model.form.LeaveSaveForm;
import sm.domain.demo.office.leave.model.form.LeaveSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowSubmission;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class LeaveTxService {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private final LeaveMapper mapper;
    private final LeaveAttachmentEntryMapper entries;
    private final LeaveAttachmentSnapshotMapper snapshots;
    private final LeaveConverter converter;
    private final LeaveWriter writer;
    private final AttachmentGateway attachments;
    private final org.springframework.beans.factory.ObjectProvider<WorkflowSubmission> submission;
    private final ObjectMapper json;
    private final OfficeReferenceReader references;
    private final List<BillMutationListener> listeners;

    Long save(LeaveSaveForm form) {
        return saveAggregate(form, "SAVE").entity().getId();
    }

    Long submit(LeaveSubmitForm form) {
        var workflow = OfficeWorkflow.require(submission);
        mapper.lockSubmission(form.getRequestId().toString());
        String requestDigest = WorkflowSubmission.fingerprint(form);
        var previous = workflow.findSubmission(form.getRequestId(), requestDigest);
        if (previous != null) {
            var original = mapper.selectById(previous.businessId());
            if (!LeaveResourceRegistration.BUSINESS_TYPE.equals(previous.businessType()) || original == null
                    || !Objects.equals(original.getClientKey(), form.getClientKey())
                    || form.getId() != null && !Objects.equals(original.getId(), form.getId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "提交请求标识与单据不匹配");
            }
            writer.requireOwned(original, "SUBMIT");
            return original.getId();
        }
        var saved = saveAggregate(form, "SUBMIT");
        var entity = saved.entity();
        String submittedStatus = BILL_STATUS_POLICY.transition(StandardBillStatusAction.SUBMIT,
                entity.getBillStatus());
        var snapshot = converter.toDetailVO(entity);
        // 冻结本轮实际显示值，不向审批人传递原单的编辑标识。
        references.names(List.of(snapshot));
        snapshot.setClientKey(null);
        snapshot.setVersion(null);
        var selected = saved.attachmentIds();
        snapshot.setAttachments(attachments.listForAggregate(LeaveResourceRegistration.RESOURCE_TYPE, entity.getId().toString())
                .stream().filter(attachment -> selected.contains(attachment.getId())).toList());
        if (snapshot.getAttachments().size() != selected.size()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假材料已变化，请重新核对");
        }
        snapshot.setLastOutcome(null);
        snapshot.setBillStatus(submittedStatus);
        snapshot.setCurrentInstanceId(null);
        Long instanceId = workflow.submit(new WorkflowSubmission.Command(LeaveResourceRegistration.BUSINESS_TYPE, entity.getId(),
                entity.getNumber(), entity.getOrgId(), entity.getApplicantId(), form.getRequestId(), requestDigest, json.writeValueAsString(snapshot),
                Map.of("days", entity.getDays().toPlainString(), "leaveType", entity.getLeaveType())));
        for (Long attachmentId : selected) {
            var retained = new LeaveAttachmentSnapshotEntity();
            retained.setLeaveId(entity.getId());
            retained.setInstanceId(instanceId);
            retained.setAttachmentId(attachmentId);
            if (snapshots.insert(retained) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "留存本轮请假材料失败");
            }
        }
        entity.setBillStatus(submittedStatus);
        entity.setCurrentInstanceId(instanceId);
        entity.setLastOutcome(null);
        if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假提交状态冲突");
        }
        return entity.getId();
    }

    void delete(LeaveDeleteForm form) {
        var entity = writer.lockOwned(form.id(), form.version(), "DELETE");
        if (!BILL_STATUS_POLICY.isEditable(entity.getBillStatus()) || entity.getCurrentInstanceId() != null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "只能删除从未提交过的暂存单");
        }
        // 已锁定且有权删除后，先核对上下游关系；拒绝时不能清理附件。
        listeners.forEach(listener -> listener.deleting(LeaveResourceRegistration.BUSINESS_TYPE, entity.getId(), entity.getOrgId()));
        try {
            attachments.deleteForAggregate(LeaveResourceRegistration.RESOURCE_TYPE, entity.getId().toString());
        } catch (IOException failure) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "清理请假附件失败");
        }
        entries.delete(new LambdaQueryWrapper<LeaveAttachmentEntryEntity>().eq(LeaveAttachmentEntryEntity::getParentId, entity.getId()));
        if (mapper.deleteById(entity.getId()) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假删除失败");
        }
    }

    private LeaveWriter.SavedLeave saveAggregate(LeaveSaveForm form, String action) {
        var saved = writer.saveAggregate(form, action);
        if (saved.attachmentsChanged()) {
            replaceAttachments(saved.entity().getId(), saved.attachmentIds(), form.getAttachmentUploadSessions());
        }
        return saved;
    }

    private void replaceAttachments(Long id, Set<Long> selected, Map<Long, String> uploadSessions) {
        if (!selected.isEmpty()) {
            var command = new AttachmentPromoteCommand();
            command.setAttachmentIds(List.copyOf(selected));
            command.setUploadSessions(uploadSessions);
            command.setBizType(LeaveResourceRegistration.RESOURCE_TYPE);
            command.setBizId(id.toString());
            try {
                attachments.promoteForAggregate(command);
            } catch (IOException failure) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "确认请假附件失败");
            }
        }
        entries.delete(new LambdaQueryWrapper<LeaveAttachmentEntryEntity>().eq(LeaveAttachmentEntryEntity::getParentId, id));
        for (Long attachmentId : selected) {
            var entry = new LeaveAttachmentEntryEntity();
            entry.setParentId(id);
            entry.setAttachmentId(attachmentId);
            if (entries.insert(entry) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "保存请假附件分录失败");
            }
        }
    }
}
