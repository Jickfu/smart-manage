package sm.domain.demo.office.leave.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.sys.development.billdesign.contract.CodeBillChoices;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatus;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowBusiness;

@Component
@RequiredArgsConstructor
public class LeaveWorkflowParticipant implements WorkflowBusiness {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private static final FieldHint LEAVE_TYPE = new FieldHint(InputKind.ENUM, CodeBillChoices.forField(LeaveEntity.class, "leaveType").stream()
            .map(choice -> new FieldOption(choice.value(), choice.label(), choice.disabled())).toList());
    private final LeaveMapper mapper;
    private final LeaveDataScope dataScope;
    @Override
    public String key() {
        return LeaveResourceRegistration.BUSINESS_TYPE;
    }

    @Override
    public String featureKey() {
        return "demo/office/leave";
    }

    @Override
    public String name() {
        return "请假申请";
    }

    @Override
    public List<Long> findVisibleIdsByNumber(String number, int limit) {
        if (number == null || number.isBlank() || limit <= 0 || !StpUtil.hasPermission(LeavePermission.DETAIL)) {
            return List.of();
        }
        var query = new LambdaQueryWrapper<LeaveEntity>().select(LeaveEntity::getId)
                .eq(LeaveEntity::getNumber, number).orderByAsc(LeaveEntity::getId).last("LIMIT " + limit);
        dataScope.apply(query, "VIEW");
        return mapper.selectList(query).stream().map(LeaveEntity::getId).toList();
    }

    @Override
    public Map<Long, String> visibleNumbers(Collection<Long> ids) {
        if (ids.isEmpty() || !StpUtil.hasPermission(LeavePermission.DETAIL)) {
            return Map.of();
        }
        var query = new LambdaQueryWrapper<LeaveEntity>().select(LeaveEntity::getId, LeaveEntity::getNumber).in(LeaveEntity::getId, ids);
        dataScope.apply(query, "VIEW");
        return mapper.selectList(query).stream().collect(Collectors.toUnmodifiableMap(LeaveEntity::getId, LeaveEntity::getNumber));
    }

    @Override
    public Map<String, String> conditionLabels() {
        return Map.of("days", "请假天数", "leaveType", "请假类型");
    }

    @Override
    public Map<String, FieldHint> fieldHints() {
        return Map.of("leaveType", LEAVE_TYPE);
    }

    @Override
    public Map<String, FieldType> conditionFields() {
        return Map.of("days", FieldType.NUMBER, "leaveType", FieldType.TEXT);
    }

    @Override
    public void lock(Long businessId, Long instanceId) {
        requireActive(businessId, instanceId);
    }

    @Override
    public void completed(Long businessId, Long instanceId, Outcome outcome) {
        var entity = requireActive(businessId, instanceId);
        // 工作流只给出本轮结果；如何回到可编辑态或进入已审核态由请假聚合负责。
        entity.setBillStatus(outcome == Outcome.APPROVED
                ? BILL_STATUS_POLICY.transition(StandardBillStatusAction.AUDIT, entity.getBillStatus())
                : BILL_STATUS_POLICY.initialStatus());
        entity.setLastOutcome(outcome.name());
        if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假状态已变化");
        }
    }

    private LeaveEntity requireActive(Long id, Long instanceId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("请假审批回写必须参与工作流事务");
        }
        var entity = mapper.selectOne(new LambdaQueryWrapper<LeaveEntity>().eq(LeaveEntity::getId, id).last("FOR UPDATE"));
        if (entity == null || !StandardBillStatus.SUBMITTED.getValue().equals(entity.getBillStatus())
                || !Objects.equals(instanceId, entity.getCurrentInstanceId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "该轮次已不是请假单的当前审批");
        }
        return entity;
    }
}
