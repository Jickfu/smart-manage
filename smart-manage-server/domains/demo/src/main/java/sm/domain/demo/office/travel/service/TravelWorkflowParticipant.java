package sm.domain.demo.office.travel.service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.common.BillNumber;
import sm.domain.demo.office.travel.constant.TravelPermission;
import sm.domain.demo.office.travel.converter.TravelConverter;
import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.domain.demo.office.travel.mapper.TravelMapper;
import sm.domain.demo.office.travel.model.entity.ExpenseEntity;
import sm.domain.demo.office.travel.model.entity.TravelEntity;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatus;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowBusiness;

/** 出差单负责单号查询和状态映射，生成报销草稿的授权动作参与引擎的结果交付事务。 */
@Component
@RequiredArgsConstructor
public class TravelWorkflowParticipant implements WorkflowBusiness {
    private static final BillStatusPolicy STATUS = BillStatusPolicy.standard();
    private final TravelMapper mapper;
    private final ExpenseMapper expenseMapper;
    private final TravelConverter converter;
    private final NumberGenerator numbers;
    private final TravelResource resource;
    @Override
    public String key() {
        return TravelResource.TYPE;
    }

    @Override
    public String featureKey() {
        return "demo/office/travel";
    }

    @Override
    public String name() {
        return "出差申请";
    }

    @Override
    public List<Long> findVisibleIdsByNumber(String number, int limit) {
        if (number == null || number.isBlank() || limit <= 0 || !StpUtil.hasPermission(TravelPermission.DETAIL)) {
            return List.of();
        }
        var query = new LambdaQueryWrapper<TravelEntity>().select(TravelEntity::getId)
                .eq(TravelEntity::getNumber, number).orderByAsc(TravelEntity::getId).last("LIMIT " + limit);
        resource.apply(query);
        return mapper.selectList(query).stream().map(TravelEntity::getId).toList();
    }

    @Override
    public Map<Long, String> visibleNumbers(Collection<Long> ids) {
        if (ids.isEmpty() || !StpUtil.hasPermission(TravelPermission.DETAIL)) {
            return Map.of();
        }
        var query = new LambdaQueryWrapper<TravelEntity>().select(TravelEntity::getId, TravelEntity::getNumber).in(TravelEntity::getId, ids);
        resource.apply(query);
        return mapper.selectList(query).stream().collect(Collectors.toUnmodifiableMap(TravelEntity::getId, TravelEntity::getNumber));
    }

    @Override
    public Map<String, FieldType> conditionFields() {
        return Map.of("estimatedAmount", FieldType.NUMBER, "departure", FieldType.TEXT, "destination", FieldType.TEXT);
    }

    @Override
    public Map<String, String> conditionLabels() {
        return Map.of("estimatedAmount", "预计费用合计", "departure", "出发地", "destination", "目的地");
    }

    @Override
    public Map<String, Map<String, FieldType>> detailFields() {
        return Map.of("entries", Map.of("item", FieldType.TEXT, "costDate", FieldType.TEXT, "amount", FieldType.NUMBER));
    }

    @Override
    public Map<String, String> detailLabels() {
        return Map.of("entries", "预计费用明细", "entries.item", "费用项目", "entries.costDate", "费用日期", "entries.amount", "预计金额");
    }

    @Override
    public String requiredAction() {
        return "createExpense";
    }

    @Override
    public void lock(Long businessId, Long instanceId) {
        requireCurrent(businessId, instanceId, StandardBillStatus.SUBMITTED);
    }

    @Override
    public void completed(Long businessId, Long instanceId, Outcome outcome) {
        var source = requireCurrent(businessId, instanceId, StandardBillStatus.SUBMITTED);
        source.setBillStatus(outcome == Outcome.APPROVED ? STATUS.transition(StandardBillStatusAction.AUDIT, source.getBillStatus()) : STATUS.initialStatus());
        source.setLastOutcome(outcome.name());
        if (mapper.updateById(source) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "出差单已变化");
        }
    }

    @Override
    public String executeAction(Long businessId, Long instanceId, String action, Long triggerId) {
        if (!requiredAction().equals(action)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "出差申请没有授权该动作");
        }
        var source = requireCurrent(businessId, instanceId, StandardBillStatus.AUDITED);
        if (!Outcome.APPROVED.name().equals(source.getLastOutcome())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "来源审批尚未通过");
        }
        // 持有来源锁后核实唯一来源关系。重放只返回既有回执，不占新号、不覆盖已补录的费用。
        var existing = expenseMapper.selectOne(new LambdaQueryWrapper<ExpenseEntity>().eq(ExpenseEntity::getSourceId, businessId).eq(ExpenseEntity::getSourceInstanceId, instanceId));
        if (existing != null) {
            if (!source.getOrgId().equals(existing.getOrgId())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "报销草稿来源组织不匹配");
            }
            return existing.getNumber();
        }
        var draft = converter.toExpense(source);
        draft.setTriggerId(triggerId);
        draft.setVersion(0);
        draft.setNumber(BillNumber.nextAvailable(numbers, ExpenseNumberReferenceProvider.REFERENCE,
                NumberGenerationContext.forOrganization(source.getOrgId(), source.getBizDate()),
                candidate -> expenseMapper.exists(new LambdaQueryWrapper<ExpenseEntity>()
                        .eq(ExpenseEntity::getOrgId, source.getOrgId())
                        .eq(ExpenseEntity::getNumber, candidate))));
        draft.setBillStatus(STATUS.initialStatus());
        draft.setActualAmount(BigDecimal.ZERO);
        if (expenseMapper.insert(draft) != 1) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "生成差旅报销草稿失败");
        }
        return draft.getNumber();
    }

    private TravelEntity requireCurrent(Long id, Long instanceId, StandardBillStatus status) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("出差审批与草稿生成要求结果交付事务");
        }
        var source = mapper.selectOne(new LambdaQueryWrapper<TravelEntity>().eq(TravelEntity::getId, id).last("FOR UPDATE"));
        if (source == null || !status.getValue().equals(source.getBillStatus()) || instanceId == null || !instanceId.equals(source.getCurrentInstanceId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "出差申请状态或审批轮次不符");
        }
        return source;
    }
}
