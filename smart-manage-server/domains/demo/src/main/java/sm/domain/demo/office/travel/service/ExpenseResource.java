package sm.domain.demo.office.travel.service;

import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.office.travel.constant.ExpensePermission;
import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.domain.demo.office.travel.model.entity.ExpenseEntity;
import sm.system.bill.BillStatusPolicy;
import sm.system.datascope.DataScopeResolver;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.response.ResultEnum;

@Component
@RequiredArgsConstructor
final class ExpenseResource implements BusinessResourceRegistration, BusinessResourceAccessPolicy {
    static final String TYPE = "demo.office.expense";
    private final DataScopeResolver resolver;
    private final ExpenseMapper mapper;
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
        return Set.of("VIEW", "SAVE");
    }

    @Override
    public void requireUploadAllowed() {
        StpUtil.checkPermission(ExpensePermission.SAVE);
    }

    @Override
    public void requireAllowed(String resourceId, BusinessResourceAction action) {
        Long id;
        try {
            id = Long.valueOf(resourceId);
            // 票据按原字符串绑定，不能让同一报销单以不同写法形成多组附件。
            if (!id.toString().equals(resourceId)) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "报销单标识无效");
        }
        boolean write = action != BusinessResourceAction.READ;
        StpUtil.checkPermission(write ? ExpensePermission.SAVE : ExpensePermission.DETAIL);
        var query = new LambdaQueryWrapper<ExpenseEntity>().eq(ExpenseEntity::getId, id);
        if (write) {
            if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new IllegalStateException("维护票据须持有报销单行锁");
            }
            query.last("FOR UPDATE");
        }
        var entity = mapper.selectOne(query);
        require(entity, write ? "SAVE" : "VIEW");
        if (write) {
            BillStatusPolicy.standard().requireEditable(entity.getBillStatus());
        }
    }

    void apply(LambdaQueryWrapper<ExpenseEntity> query) {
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
                .eq(scope.selfIncluded(), ExpenseEntity::getApplicantId, scope.currentUserId())
                .or(scope.selfIncluded() && byOrg)
                .in(byOrg, ExpenseEntity::getOrgId, scope.orgIds()));
    }

    void require(ExpenseEntity entity, String action) {
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "差旅报销单不存在");
        }
        var scope = resolver.resolve(TYPE, action);
        if (!scope.all() && !scope.orgIds().contains(entity.getOrgId()) && !(scope.selfIncluded() && scope.currentUserId().equals(entity.getApplicantId()))) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权访问该差旅报销单");
        }
    }
}
