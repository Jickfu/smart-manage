package sm.domain.demo.procurement.purchaserequisition.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.system.datascope.DataScope;
import sm.system.datascope.DataScopeResolver;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 采购申请对 SELF 的领域解释固定为申请人，而不是创建人。 */
@Component
@RequiredArgsConstructor
final class PurchaseRequisitionDataScope {
    private final DataScopeResolver dataScopeResolver;

    void apply(LambdaQueryWrapper<PurchaseRequisitionEntity> query, String action) {
        apply(query, resolve(action));
    }

    DataScope resolve(String action) {
        return dataScopeResolver.resolve(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, action);
    }

    void apply(LambdaQueryWrapper<PurchaseRequisitionEntity> query, DataScope scope) {
        if (scope.all()) {
            return;
        }
        boolean byOrg = !scope.orgIds().isEmpty();
        if (!scope.selfIncluded() && !byOrg) {
            // 与首页统计一致，空范围显式拒绝所有行，不能假定某个主键不存在。
            query.apply("1 = 0");
            return;
        }
        query.and(condition -> condition
                .eq(scope.selfIncluded(), PurchaseRequisitionEntity::getApplicantId, scope.currentUserId())
                .or(scope.selfIncluded() && byOrg)
                .in(byOrg, PurchaseRequisitionEntity::getOrgId, scope.orgIds()));
    }

    void requireAllowed(PurchaseRequisitionEntity entity, String action) {
        if (!allows(entity, resolve(action))) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权访问该采购申请");
        }
    }

    boolean allows(PurchaseRequisitionEntity entity, DataScope scope) {
        return scope.all() || scope.orgIds().contains(entity.getOrgId())
                || scope.selfIncluded() && scope.currentUserId().equals(entity.getApplicantId());
    }
}
