package sm.domain.demo.office.leave.service;

import java.util.Objects;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentSnapshotMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentEntryEntity;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentSnapshotEntity;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.system.bill.BillStatusPolicy;
import sm.system.exception.BizException;
import sm.system.resource.AttachmentResourceAccessPolicy;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowSubmission;

@Component
@RequiredArgsConstructor
final class LeaveResourceRegistration implements BusinessResourceRegistration, AttachmentResourceAccessPolicy {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    static final String RESOURCE_TYPE = "demo.office.leave";
    static final String BUSINESS_TYPE = RESOURCE_TYPE;
    private final LeaveMapper mapper;
    private final LeaveAttachmentEntryMapper entries;
    private final LeaveAttachmentSnapshotMapper snapshots;
    private final LeaveDataScope dataScope;
    private final org.springframework.beans.factory.ObjectProvider<WorkflowSubmission> submission;
    private final CurrentUserContext currentUser;
    @Override
    public String resourceType() {
        return RESOURCE_TYPE;
    }

    @Override
    public BusinessResourceAccessPolicy accessPolicy() {
        return this;
    }

    @Override
    public String resourceName() {
        return "请假申请";
    }

    @Override
    public boolean supportsDataScope() {
        return true;
    }

    @Override
    public Set<String> dataScopeActions() {
        return Set.of("VIEW", "SAVE", "SUBMIT", "DELETE");
    }

    @Override
    public void requireUploadAllowed() {
        StpUtil.checkPermission(LeavePermission.SAVE);
    }

    @Override
    public void requireAllowed(String resourceId, BusinessResourceAction action) {
        // 通用确认接口只写平台映射，无法同时写入请假单当前选材，必须由单据保存或提交确认。
        if (action == BusinessResourceAction.ATTACH) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "请通过保存或提交请假申请确认附件");
        }
        var entity = require(resourceId, action != BusinessResourceAction.READ);
        if (action == BusinessResourceAction.READ) {
            StpUtil.checkPermission(LeavePermission.DETAIL);
            dataScope.requireAllowed(entity, "VIEW");
        } else {
            requireMutable(entity);
        }
    }

    @Override
    public void requireAttachmentAllowed(String resourceId, Long attachmentId, BusinessResourceAction action) {
        var entity = require(resourceId, action != BusinessResourceAction.READ);
        if (action != BusinessResourceAction.READ) {
            requireMutable(entity);
            requireUnretained(entity.getId(), attachmentId);
            return;
        }
        if (StpUtil.hasPermission(LeavePermission.DETAIL) && dataScope.allows(entity, "VIEW")
                && entries.selectCount(new LambdaQueryWrapper<LeaveAttachmentEntryEntity>().eq(LeaveAttachmentEntryEntity::getParentId, entity.getId())
                        .eq(LeaveAttachmentEntryEntity::getAttachmentId, attachmentId)) > 0) {
            return;
        }
        var history = submission.getIfAvailable();
        if (history != null) {
            // 只检查实际引用这份材料的轮次，不把其他轮次的参与资格扩展到本件。
            var instanceIds = snapshots.selectList(new LambdaQueryWrapper<LeaveAttachmentSnapshotEntity>()
                    .select(LeaveAttachmentSnapshotEntity::getInstanceId)
                    .eq(LeaveAttachmentSnapshotEntity::getLeaveId, entity.getId()).eq(LeaveAttachmentSnapshotEntity::getAttachmentId, attachmentId))
                    .stream().map(LeaveAttachmentSnapshotEntity::getInstanceId).toList();
            if (!instanceIds.isEmpty() && history.canReadAny(BUSINESS_TYPE, entity.getId(), instanceIds)) {
                return;
            }
        }
        throw new BizException(ResultEnum.PERMISSION_ERROR, "无权读取该轮次附件");
    }

    @Override
    public Set<Long> selectedAttachmentIds(String resourceId) {
        return entries.selectAttachmentIds(Long.valueOf(resourceId));
    }

    @Override
    public void removeAttachmentSelection(String resourceId, Long attachmentId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("移除请假材料须与附件删除共用事务");
        }
        // 申请人可能已在草稿中取消选择，允许没有对应分录。
        entries.delete(new LambdaQueryWrapper<LeaveAttachmentEntryEntity>()
                .eq(LeaveAttachmentEntryEntity::getParentId, Long.valueOf(resourceId))
                .eq(LeaveAttachmentEntryEntity::getAttachmentId, attachmentId));
    }

    private LeaveEntity require(String resourceId, boolean lock) {
        if (lock && !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("维护请假附件须持有主单锁");
        }
        Long id;
        try {
            id = Long.valueOf(resourceId);
        } catch (RuntimeException failure) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "请假资源标识无效");
        }
        var query = new LambdaQueryWrapper<LeaveEntity>().eq(LeaveEntity::getId, id);
        if (lock) {
            query.last("FOR UPDATE");
        }
        var entity = mapper.selectOne(query);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "请假申请不存在");
        }
        return entity;
    }

    private void requireMutable(LeaveEntity entity) {
        StpUtil.checkPermission(LeavePermission.SAVE);
        dataScope.requireAllowed(entity, "SAVE");
        requireMutableState(entity);
    }

    private void requireMutableState(LeaveEntity entity) {
        if (!Objects.equals(entity.getApplicantId(), currentUser.getUserId())
                || !BILL_STATUS_POLICY.isEditable(entity.getBillStatus())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "只有申请人可以维护暂存单附件");
        }
    }

    private void requireUnretained(Long leaveId, Long attachmentId) {
        if (snapshots.selectCount(new LambdaQueryWrapper<LeaveAttachmentSnapshotEntity>()
                .eq(LeaveAttachmentSnapshotEntity::getLeaveId, leaveId).eq(LeaveAttachmentSnapshotEntity::getAttachmentId, attachmentId)) > 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "历史轮次已引用此附件，只能从新草稿中移除选择，不能修改或删除原件");
        }
    }
}
