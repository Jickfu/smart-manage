package sm.domain.demo.office.travel.service;

import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.demo.office.travel.model.entity.TravelEntity;
import sm.system.datascope.DataScopeResolver;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.response.ResultEnum;

@Component
@RequiredArgsConstructor
final class TravelResource implements BusinessResourceRegistration, BusinessResourceAccessPolicy {
    static final String TYPE = "demo.office.travel";
    private final DataScopeResolver resolver;

    @Override
    public String resourceType() {
        return TYPE;
    }

    @Override
    public BusinessResourceAccessPolicy accessPolicy() {
        return this;
    }

    @Override
    public boolean supportsDataScope() {
        return true;
    }

    @Override
    public Set<String> dataScopeActions() {
        return Set.of("VIEW", "SAVE", "SUBMIT");
    }

    @Override
    public void requireUploadAllowed() {
        throw new BizException(ResultEnum.PERMISSION_ERROR, "出差申请不接收票据，请在报销单补录");
    }

    @Override
    public void requireAllowed(String resourceId, BusinessResourceAction action) {
        throw new BizException(ResultEnum.PERMISSION_ERROR, "出差申请没有附件资源");
    }

    void apply(LambdaQueryWrapper<TravelEntity> query) {
        var scope = resolver.resolve(TYPE, "VIEW");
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
                .eq(scope.selfIncluded(), TravelEntity::getApplicantId, scope.currentUserId())
                .or(scope.selfIncluded() && byOrg)
                .in(byOrg, TravelEntity::getOrgId, scope.orgIds()));
    }

    void require(TravelEntity entity, String action) {
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "出差申请不存在");
        }
        var scope = resolver.resolve(TYPE, action);
        if (!scope.all() && !scope.orgIds().contains(entity.getOrgId()) && !(scope.selfIncluded() && scope.currentUserId().equals(entity.getApplicantId()))) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权访问该出差申请");
        }
    }
}
