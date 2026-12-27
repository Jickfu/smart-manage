package sm.domain.demo.procurement.purchaserequisition.service;

import java.util.Objects;
import java.util.stream.Collectors;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.demo.common.BillNumber;
import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionNumberKeys;
import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionPermission;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatus;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 采购申请包内事务实现，只允许公开 Service 委托调用。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class PurchaseRequisitionTxService {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private final CurrentUserContext currentUserContext;
    private final PurchaseRequisitionMapper mapper;
    private final PurchaseRequisitionEntryMapper entryMapper;
    private final AttachmentGateway attachmentGateway;
    private final NumberGenerator numberGenerator;
    private final PurchaseRequisitionDataScope dataScope;

    public Long save(PurchaseRequisitionSaveForm form) {
        return save(form, PurchaseRequisitionResourceRegistration.ACTION_SAVE);
    }

    private Long save(PurchaseRequisitionSaveForm form, String action) {
        PurchaseRequisitionEntity entity;
        if (form.getId() == null) {
            // 同一会话的其他窗口也能切换组织。取号前核对草稿归属，实际归属只取服务端会话。
            Long orgId = currentUserContext.getOrgId();
            if (form.getExpectedOrgId() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "新增采购申请缺少原组织，请重新打开新增页");
            }
            if (!orgId.equals(form.getExpectedOrgId())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "当前组织已变化，请在其他窗口切回原组织后重试");
            }
            entity = new PurchaseRequisitionEntity();
            entity.setOrgId(orgId);
            entity.setApplicantId(currentUserContext.getUserId());
            entity.setBillStatus(BILL_STATUS_POLICY.initialStatus());
        } else {
            entity = requireEntity(form.getId());
        }
        // 新单按会话确定归属，已有单据按加锁后的归属校验，均先于取号和状态、版本判断。
        dataScope.requireAllowed(entity, action);
        if (form.getId() != null) {
            BILL_STATUS_POLICY.requireEditable(entity.getBillStatus());
            requireVersion(entity, form.getVersion());
        }
        if (PurchaseRequisitionResourceRegistration.ACTION_SUBMIT.equals(action) && hasNewAttachments(form)) {
            StpUtil.checkPermission(PurchaseRequisitionPermission.SAVE);
            dataScope.requireAllowed(entity, PurchaseRequisitionResourceRegistration.ACTION_SAVE);
        }
        entity.setSubject(form.getSubject().trim());
        entity.setBizDate(form.getBizDate());
        entity.setRequiredDate(form.getRequiredDate());
        entity.setReason(form.getReason());

        if (form.getId() == null) {
            Long orgId = entity.getOrgId();
            entity.setNumber(BillNumber.nextAvailable(numberGenerator, PurchaseRequisitionNumberKeys.PURCHASE_REQUISITION_REFERENCE,
                    NumberGenerationContext.forOrganization(orgId, form.getBizDate()),
                    candidate -> mapper.exists(new LambdaQueryWrapper<PurchaseRequisitionEntity>()
                            .eq(PurchaseRequisitionEntity::getOrgId, orgId)
                            .eq(PurchaseRequisitionEntity::getNumber, candidate))));
            if (mapper.insert(entity) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "新增采购申请失败");
            }
        } else if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "采购申请已被其他用户修改，请刷新后重试");
        }

        // 明细属于采购申请聚合，保存时按请求中的 entries 整体替换。
        entryMapper.delete(new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>()
                .eq(PurchaseRequisitionEntryEntity::getParentId, entity.getId()));
        int sort = 1;
        for (PurchaseRequisitionEntryForm entryForm : form.getEntries()) {
            PurchaseRequisitionEntryEntity entry = new PurchaseRequisitionEntryEntity();
            entry.setParentId(entity.getId());
            entry.setMaterialName(entryForm.getMaterialName().trim());
            entry.setSpecification(entryForm.getSpecification());
            entry.setUnit(entryForm.getUnit().trim());
            entry.setQuantity(entryForm.getQuantity());
            entry.setRequiredDate(entryForm.getRequiredDate());
            entry.setRemark(entryForm.getRemark());
            entry.setSort(entryForm.getSort() == null ? sort : entryForm.getSort());
            if (entryMapper.insert(entry) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "采购申请明细写入失败");
            }
            sort++;
        }
        promoteAttachments(form, entity.getId());
        return entity.getId();
    }

    public Long submit(PurchaseRequisitionSubmitForm form) {
        // 保存聚合与推进状态必须处于同一事务，支持新增页和未保存修改直接提交。
        Long id = save(form, PurchaseRequisitionResourceRegistration.ACTION_SUBMIT);
        PurchaseRequisitionEntity entity = requireEntity(id);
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
        PurchaseRequisitionEntity entity = requireEntity(id);
        dataScope.requireAllowed(entity, PurchaseRequisitionResourceRegistration.ACTION_DELETE);
        BILL_STATUS_POLICY.requireEditable(entity.getBillStatus());
        requireVersion(entity, version);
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

    private PurchaseRequisitionEntity requireEntity(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购申请ID不能为空");
        }
        PurchaseRequisitionEntity entity = mapper.selectForUpdate(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "采购申请不存在");
        }
        return entity;
    }

    private void requireVersion(PurchaseRequisitionEntity entity, Integer version) {
        if (version == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "修改采购申请时乐观锁版本号不能为空");
        }
        if (!Objects.equals(entity.getVersion(), version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "采购申请已被其他用户修改，请刷新后重试");
        }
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
}
