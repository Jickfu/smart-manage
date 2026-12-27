package sm.domain.demo.office.leave.service;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import sm.domain.demo.common.BillNumber;
import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.common.OfficeWorkflow;
import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.converter.LeaveConverter;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentSnapshotMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentEntryEntity;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentSnapshotEntity;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.form.LeaveDeleteForm;
import sm.domain.demo.office.leave.model.form.LeaveSaveForm;
import sm.domain.demo.office.leave.model.form.LeaveSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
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
    private final LeaveDataScope dataScope;
    private final CurrentUserContext currentUser;
    private final NumberGenerator numbers;
    private final AttachmentGateway attachments;
    private final org.springframework.beans.factory.ObjectProvider<WorkflowSubmission> submission;
    private final ObjectMapper json;
    private final OfficeReferenceReader references;

    Long save(LeaveSaveForm form) {
        return saveAggregate(form, "SAVE").entity().getId();
    }

    Long submit(LeaveSubmitForm form) {
        var workflow = OfficeWorkflow.require(submission);
        mapper.lockSubmission(form.getRequestId().toString());
        String requestDigest = OfficeWorkflow.fingerprint(form);
        var previous = workflow.findSubmission(form.getRequestId(), requestDigest);
        if (previous != null) {
            var original = mapper.selectById(previous.businessId());
            if (!LeaveResourceRegistration.BUSINESS_TYPE.equals(previous.businessType()) || original == null
                    || !Objects.equals(original.getClientKey(), form.getClientKey())
                    || form.getId() != null && !Objects.equals(original.getId(), form.getId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "提交请求标识与单据不匹配");
            }
            requireOwner(original);
            dataScope.requireAllowed(original, "SUBMIT");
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
        var entity = lock(form.id());
        dataScope.requireAllowed(entity, "DELETE");
        requireOwner(entity);
        requireVersion(entity, form.version());
        if (!BILL_STATUS_POLICY.isEditable(entity.getBillStatus()) || entity.getCurrentInstanceId() != null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "只能删除从未提交过的暂存单");
        }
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

    private record SavedLeave(LeaveEntity entity, Set<Long> attachmentIds) {
    }

    private SavedLeave saveAggregate(LeaveSaveForm form, String action) {
        if (!form.getEndTime().isAfter(form.getStartTime())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "结束时间必须晚于开始时间");
        }
        LeaveEntity entity;
        if (form.getId() == null) {
            entity = new LeaveEntity();
            entity.setClientKey(form.getClientKey());
            Long orgId = currentUser.getOrgId();
            if (!orgId.equals(form.getExpectedOrgId())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "当前组织已变化，请切回原组织或刷新后重新创建");
            }
            entity.setOrgId(orgId);
            entity.setApplicantId(currentUser.getUserId());
            entity.setBillStatus(BILL_STATUS_POLICY.initialStatus());
            entity.setVersion(0);
        } else {
            entity = lock(form.getId());
        }
        // 对已有单据先按锁定后的归属复核范围，范围外不能以版本或状态差异探知单据变化。
        dataScope.requireAllowed(entity, action);
        if (form.getId() != null) {
            requireOwner(entity);
            requireVersion(entity, form.getVersion());
            BILL_STATUS_POLICY.requireEditable(entity.getBillStatus());
            if (!Objects.equals(entity.getClientKey(), form.getClientKey())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "单据编辑标识不匹配");
            }
        }
        entity.setBizDate(form.getBizDate());
        entity.setLeaveType(form.getLeaveType());
        entity.setStartTime(form.getStartTime());
        entity.setEndTime(form.getEndTime());
        entity.setDays(form.getDays());
        entity.setReason(form.getReason().trim());
        // 锁定主单后核对本轮选材。省略附件沿用原选择，提交权限只允许原样送审。
        Set<Long> current = form.getId() == null ? Set.of() : entries.selectAttachmentIds(entity.getId());
        Set<Long> selected = form.getAttachmentIds() == null ? current : new LinkedHashSet<>(form.getAttachmentIds());
        boolean changed = !selected.equals(current);
        if (changed && "SUBMIT".equals(action)) {
            StpUtil.checkPermission(LeavePermission.SAVE);
            dataScope.requireAllowed(entity, "SAVE");
        }
        if (form.getId() == null) {
            entity.setNumber(BillNumber.nextAvailable(numbers, LeaveNumberReferenceProvider.REFERENCE,
                    NumberGenerationContext.forOrganization(entity.getOrgId(), form.getBizDate()),
                    candidate -> mapper.exists(new LambdaQueryWrapper<LeaveEntity>()
                            .eq(LeaveEntity::getOrgId, entity.getOrgId())
                            .eq(LeaveEntity::getNumber, candidate))));
        }
        int affected = form.getId() == null ? mapper.insert(entity) : mapper.updateById(entity);
        if (affected != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假数据已变化");
        }
        if (changed) {
            replaceAttachments(entity.getId(), selected, form.getAttachmentUploadSessions());
        }
        return new SavedLeave(entity, selected);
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

    private LeaveEntity lock(Long id) {
        var entity = mapper.selectOne(new LambdaQueryWrapper<LeaveEntity>().eq(LeaveEntity::getId, id).last("FOR UPDATE"));
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "请假申请不存在");
        }
        return entity;
    }

    private void requireOwner(LeaveEntity entity) {
        if (!Objects.equals(entity.getApplicantId(), currentUser.getUserId())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "只能修改本人的请假申请");
        }
    }

    private void requireVersion(LeaveEntity entity, Integer version) {
        if (!Objects.equals(entity.getVersion(), version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假申请已变化，请刷新");
        }
    }
}
