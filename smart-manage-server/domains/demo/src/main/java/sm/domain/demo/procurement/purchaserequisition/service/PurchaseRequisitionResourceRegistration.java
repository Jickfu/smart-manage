package sm.domain.demo.procurement.purchaserequisition.service;

import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionPermission;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.system.bill.BillStatusPolicy;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.response.ResultEnum;

/** 采购申请附件资源注册，附件权限继承采购申请的单据权限和暂存状态。 */
@Component
@RequiredArgsConstructor
final class PurchaseRequisitionResourceRegistration implements BusinessResourceRegistration, BusinessResourceAccessPolicy {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    static final String RESOURCE_TYPE = "demo.procurement.purchase-requisition";
    static final String ACTION_VIEW = "VIEW";
    static final String ACTION_SAVE = "SAVE";
    static final String ACTION_DELETE = "DELETE";
    static final String ACTION_SUBMIT = "SUBMIT";
    private final PurchaseRequisitionMapper mapper;
    private final PurchaseRequisitionDataScope dataScope;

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
        return "采购申请";
    }

    @Override
    public boolean supportsDataScope() {
        return true;
    }

    @Override
    public Set<String> dataScopeActions() {
        return Set.of(ACTION_VIEW, ACTION_SAVE, ACTION_DELETE, ACTION_SUBMIT);
    }

    @Override
    public void requireUploadAllowed() {
        StpUtil.checkPermission(PurchaseRequisitionPermission.SAVE);
    }

    @Override
    public void requireAllowed(String resourceId, BusinessResourceAction action) {
        Long purchaseRequisitionId;
        try {
            purchaseRequisitionId = Long.valueOf(resourceId);
            // 附件按原字符串绑定，必须与主单详情和删除使用的十进制 ID 完全一致。
            if (!purchaseRequisitionId.toString().equals(resourceId)) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "采购申请资源标识非法");
        }
        // 独立附件事务也先锁主单据，再锁附件，避免提交和附件变更交错生效。
        PurchaseRequisitionEntity entity = action == BusinessResourceAction.READ
                ? mapper.selectById(purchaseRequisitionId)
                : mapper.selectForUpdate(purchaseRequisitionId);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "采购申请不存在");
        }
        if (action == BusinessResourceAction.READ) {
            StpUtil.checkPermission(PurchaseRequisitionPermission.DETAIL);
            dataScope.requireAllowed(entity, ACTION_VIEW);
            return;
        }
        StpUtil.checkPermission(PurchaseRequisitionPermission.SAVE);
        dataScope.requireAllowed(entity, ACTION_SAVE);
        if (!BILL_STATUS_POLICY.isEditable(entity.getBillStatus())) {
            throw new BizException(ResultEnum.BILL_STATUS_ERROR, "非暂存采购申请不允许维护附件");
        }
    }
}
