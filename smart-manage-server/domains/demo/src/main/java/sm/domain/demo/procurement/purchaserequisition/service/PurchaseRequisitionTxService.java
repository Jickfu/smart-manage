package sm.domain.demo.procurement.purchaserequisition.service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionPermission;
import sm.domain.demo.procurement.purchaserequisition.converter.PurchaseRequisitionConverter;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.development.billdesign.contract.BillMutation;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatus;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 采购申请包内事务实现，只允许公开 Service 委托调用。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class PurchaseRequisitionTxService {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private final PurchaseRequisitionWriter writer;
    private final PurchaseRequisitionMapper mapper;
    private final PurchaseRequisitionEntryMapper entryMapper;
    private final AttachmentGateway attachmentGateway;
    private final PurchaseRequisitionDataScope dataScope;
    private final List<BillMutationListener> listeners;

    public Long save(PurchaseRequisitionSaveForm form) {
        return save(form, PurchaseRequisitionResourceRegistration.ACTION_SAVE);
    }

    private Long save(PurchaseRequisitionSaveForm form, String action) {
        var entity = writer.prepare(form, action);
        if (PurchaseRequisitionResourceRegistration.ACTION_SUBMIT.equals(action) && hasNewAttachments(form)) {
            StpUtil.checkPermission(PurchaseRequisitionPermission.SAVE);
            dataScope.requireAllowed(entity, PurchaseRequisitionResourceRegistration.ACTION_SAVE);
        }
        var written = writer.write(form, entity);
        promoteAttachments(form, written.bill().getId());
        // 初次写入尚无关联。补录与提交按持久行身份维护上下游，监听器拒绝时整单回滚。
        if (form.getId() != null && !listeners.isEmpty()) {
            var bill = written.bill();
            var mutation = new BillMutation(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, bill.getId(),
                    PurchaseRequisitionConverter.headerValues(bill), Set.copyOf(written.rowIds()), bill.getOrgId());
            listeners.forEach(listener -> listener.saved(mutation));
        }
        return written.bill().getId();
    }

    private boolean hasNewAttachments(PurchaseRequisitionSaveForm form) {
        if (form.getAttachmentIds() == null || form.getAttachmentIds().isEmpty()) {
            return false;
        }
        if (form.getId() == null) {
            return true;
        }
        // 提交时客户端会一并回传正式附件。持有主单锁后核实实际绑定，不能靠客户端会话映射判定是否新增。
        var activeIds = attachmentGateway.listForAggregate(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE,
                form.getId().toString()).stream().map(AttachmentReference::getId).collect(Collectors.toSet());
        return !activeIds.containsAll(form.getAttachmentIds());
    }

    private void promoteAttachments(PurchaseRequisitionSaveForm form, Long purchaseRequisitionId) {
        if (form.getAttachmentIds() == null || form.getAttachmentIds().isEmpty()) {
            return;
        }
        AttachmentPromoteCommand attachmentCommand = new AttachmentPromoteCommand();
        attachmentCommand.setAttachmentIds(form.getAttachmentIds().stream().distinct().toList());
        attachmentCommand.setUploadSessions(form.getAttachmentUploadSessions());
        attachmentCommand.setBizType(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE);
        attachmentCommand.setBizId(String.valueOf(purchaseRequisitionId));
        try {
            // 与采购申请写操作加入同一数据库事务；对象键不因 TEMP 提升而移动。
            attachmentGateway.promoteForAggregate(attachmentCommand);
        } catch (java.io.IOException exception) {
            // 外部异常原文仅保留在服务端原因链，客户端使用固定安全说明。
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "采购申请附件确认失败", exception);
        }
    }

    public Long submit(PurchaseRequisitionSubmitForm form) {
        // 保存聚合与推进状态必须处于同一事务，支持新增页和未保存修改直接提交。
        Long id = save(form, PurchaseRequisitionResourceRegistration.ACTION_SUBMIT);
        PurchaseRequisitionEntity entity = writer.requireEntity(id);
        Integer version = entity.getVersion();
        String nextStatus = BILL_STATUS_POLICY.transition(StandardBillStatusAction.SUBMIT,
                entity.getBillStatus());
        entity.setBillStatus(nextStatus);
        // version 递增交给 MyBatis-Plus 乐观锁插件，Wrapper 额外保证状态与版本原子匹配。
        int updated = mapper.update(entity, new LambdaUpdateWrapper<PurchaseRequisitionEntity>()
                .eq(PurchaseRequisitionEntity::getId, id)
                .eq(PurchaseRequisitionEntity::getBillStatus, StandardBillStatus.SAVED.getValue())
                .eq(PurchaseRequisitionEntity::getVersion, version));
        if (updated != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "采购申请状态或版本已变化，请刷新后重试");
        }
        return id;
    }

    public void deleteById(Long id, Integer version) {
        PurchaseRequisitionEntity entity = writer.requireEntity(id);
        dataScope.requireAllowed(entity, PurchaseRequisitionResourceRegistration.ACTION_DELETE);
        BILL_STATUS_POLICY.requireEditable(entity.getBillStatus());
        writer.requireVersion(entity, version);
        for (var listener : listeners) {
            listener.deleting(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, id, entity.getOrgId());
        }
        try {
            attachmentGateway.deleteForAggregate(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE,
                    String.valueOf(id));
        } catch (java.io.IOException exception) {
            // 外部异常原文仅保留在服务端原因链，客户端使用固定安全说明。
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "采购申请附件删除失败", exception);
        }
        entryMapper.delete(new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>()
                .eq(PurchaseRequisitionEntryEntity::getParentId, id));
        int deleted = mapper.delete(new LambdaQueryWrapper<PurchaseRequisitionEntity>()
                .eq(PurchaseRequisitionEntity::getId, id)
                .eq(PurchaseRequisitionEntity::getVersion, version)
                .eq(PurchaseRequisitionEntity::getBillStatus, StandardBillStatus.SAVED.getValue()));
        if (deleted != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "采购申请状态或版本已变化，请刷新后重试");
        }
    }
}
