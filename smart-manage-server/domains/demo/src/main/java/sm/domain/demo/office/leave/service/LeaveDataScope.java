package sm.domain.demo.office.leave.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.system.datascope.DataScopeResolver;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Component
@RequiredArgsConstructor
final class LeaveDataScope {
    private final DataScopeResolver resolver;
    void apply(LambdaQueryWrapper<LeaveEntity> query, String action) {
        var scope = resolver.resolve(LeaveResourceRegistration.RESOURCE_TYPE, action);
        if (scope.all()) {
            return;
        }
        boolean byOrg = !scope.orgIds().isEmpty();
        if (!scope.selfIncluded() && !byOrg) {
            // 空范围必须拒绝所有行，不能假设某个主键永远不存在。
            query.apply("1 = 0");
            return;
        }
        query.and(condition -> condition
                .eq(scope.selfIncluded(), LeaveEntity::getApplicantId, scope.currentUserId())
                .or(scope.selfIncluded() && byOrg)
                .in(byOrg, LeaveEntity::getOrgId, scope.orgIds()));
    }

    boolean allows(LeaveEntity entity, String action) {
        var scope = resolver.resolve(LeaveResourceRegistration.RESOURCE_TYPE, action);
        return scope.all() || scope.orgIds().contains(entity.getOrgId())
                || scope.selfIncluded() && scope.currentUserId().equals(entity.getApplicantId());
    }

    void requireAllowed(LeaveEntity entity, String action) {
        if (!allows(entity, action)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权访问该请假申请");
        }
    }
}
