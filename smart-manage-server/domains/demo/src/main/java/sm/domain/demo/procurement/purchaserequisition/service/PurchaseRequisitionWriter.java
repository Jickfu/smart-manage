package sm.domain.demo.procurement.purchaserequisition.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.demo.common.BillNumber;
import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionNumberKeys;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.bill.BillStatusPolicy;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 原生采购申请与跨单据新增共用写入路径，始终参与上层事务。 */
@Component
@RequiredArgsConstructor
class PurchaseRequisitionWriter {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private final CurrentUserContext currentUserContext;
    private final PurchaseRequisitionMapper mapper;
    private final PurchaseRequisitionEntryMapper entryMapper;
    private final NumberGenerator numberGenerator;
    private final PurchaseRequisitionDataScope dataScope;

    record Written(PurchaseRequisitionEntity bill, List<Long> rowIds) {
    }

    PurchaseRequisitionEntity prepare(PurchaseRequisitionSaveForm form, String action) {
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
        entity.setSubject(form.getSubject().trim());
        entity.setBizDate(form.getBizDate());
        entity.setRequiredDate(form.getRequiredDate());
        entity.setReason(form.getReason());
        return entity;
    }

    /** 转换草稿只携带公开业务字段，附件由原生单据事务独立管理。 */
    Written createDraft(PurchaseRequisitionSaveForm form) {
        return write(form, prepare(form, PurchaseRequisitionResourceRegistration.ACTION_SAVE));
    }

    Written write(PurchaseRequisitionSaveForm form, PurchaseRequisitionEntity entity) {
        // 主单已经锁定，先验证原明细的完整性和归属，再取号或改动任何一行。
        var removed = verifyEntries(form);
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

        if (!removed.isEmpty() && entryMapper.delete(new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>()
                .eq(PurchaseRequisitionEntryEntity::getParentId, entity.getId())
                .in(PurchaseRequisitionEntryEntity::getId, removed)) != removed.size()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "采购明细已变化，请刷新后重试");
        }
        var rowIds = new ArrayList<Long>();
        int sort = 1;
        for (var entryForm : form.getEntries()) {
            var entry = entry(entryForm);
            entry.setParentId(entity.getId());
            // 明细数组的先后顺序是唯一排序依据，不能让旧 sort 覆盖用户本次重排。
            entry.setSort(sort);
            if (entry.getId() == null) {
                if (entryMapper.insert(entry) != 1) {
                    throw new BizException(ResultEnum.PERSISTENCE_ERROR, "采购申请明细写入失败");
                }
            } else if (entryMapper.updateById(entry) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "采购明细已变化，请刷新后重试");
            }
            rowIds.add(entry.getId());
            sort++;
        }
        return new Written(entity, rowIds);
    }

    static PurchaseRequisitionEntryEntity entry(PurchaseRequisitionEntryForm form) {
        var entry = new PurchaseRequisitionEntryEntity();
        entry.setId(form.getId());
        entry.setMaterialName(form.getMaterialName().trim());
        entry.setSpecification(form.getSpecification());
        entry.setUnit(form.getUnit().trim());
        entry.setQuantity(form.getQuantity());
        entry.setRequiredDate(form.getRequiredDate());
        entry.setRemark(form.getRemark());
        return entry;
    }

    private List<Long> verifyEntries(PurchaseRequisitionSaveForm form) {
        var remaining = new HashSet<Long>();
        if (form.getId() != null) {
            entryMapper.selectList(new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>()
                    .select(PurchaseRequisitionEntryEntity::getId)
                    .eq(PurchaseRequisitionEntryEntity::getParentId, form.getId()))
                    .forEach(item -> remaining.add(item.getId()));
        }
        for (var line : form.getEntries()) {
            if (line.getId() != null && !remaining.remove(line.getId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "采购明细不属于当前单据或重复提交");
            }
        }
        // 显式确认删除，已有行不能因为漏传 ID 悄悄变成新行。
        var removed = form.getRemovedEntryIds();
        if (removed == null || remaining.size() != removed.size() || !remaining.equals(new HashSet<>(removed))) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "采购明细不完整，请重新加载再修改");
        }
        return removed;
    }

    PurchaseRequisitionEntity requireEntity(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购申请ID不能为空");
        }
        PurchaseRequisitionEntity entity = mapper.selectForUpdate(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "采购申请不存在");
        }
        return entity;
    }

    void requireVersion(PurchaseRequisitionEntity entity, Integer version) {
        if (version == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "修改采购申请时乐观锁版本号不能为空");
        }
        if (!Objects.equals(entity.getVersion(), version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "采购申请已被其他用户修改，请刷新后重试");
        }
    }
}
