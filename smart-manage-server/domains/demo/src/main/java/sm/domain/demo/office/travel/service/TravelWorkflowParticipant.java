package sm.domain.demo.office.travel.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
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

/** 出差单负责单号查询和状态映射。生成报销草稿与调用业务服务的流程节点共用事务。 */
@Component
@RequiredArgsConstructor
public class TravelWorkflowParticipant implements WorkflowBusiness {
    private static final String CREATE_EXPENSE = "createExpense";
    private static final String DAYS_BETWEEN = "daysBetween";
    private static final List<BusinessService> SERVICES = List.of(
            new BusinessService(CREATE_EXPENSE, "生成差旅报销草稿", List.of(new Parameter("travelId", "出差申请 ID", FieldType.TEXT, true)),
                    new Parameter("expenseId", "报销单 ID", FieldType.TEXT, true), true, true),
            new BusinessService(DAYS_BETWEEN, "计算日期间隔", List.of(new Parameter("startDate", "开始日期", FieldType.TEXT, true), new Parameter("endDate", "结束日期", FieldType.TEXT, true)),
                    new Parameter("days", "相差天数", FieldType.NUMBER, true)));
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
        // 新增来源使用带点的字段名，避免与已有流程中声明的 travelId、startDate 等变量冲突。
        return Map.of("estimatedAmount", FieldType.NUMBER, "departure", FieldType.TEXT, "destination", FieldType.TEXT,
                "travel.id", FieldType.TEXT, "travel.startDate", FieldType.TEXT, "travel.endDate", FieldType.TEXT);
    }

    @Override
    public Map<String, String> conditionLabels() {
        return Map.of("estimatedAmount", "预计费用合计", "departure", "出发地", "destination", "目的地",
                "travel.id", "出差申请 ID", "travel.startDate", "出差开始日期", "travel.endDate", "出差结束日期");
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
    public List<BusinessService> services() {
        return SERVICES;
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
    public Object executeService(ServiceContext context, String serviceCode, Map<String, Object> inputs) {
        if (DAYS_BETWEEN.equals(serviceCode)) {
            LocalDate start = date(inputs.get("startDate"), "开始日期");
            LocalDate end = date(inputs.get("endDate"), "结束日期");
            if (end.isBefore(start)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "结束日期不得早于开始日期");
            }
            return BigDecimal.valueOf(ChronoUnit.DAYS.between(start, end));
        }
        if (!CREATE_EXPENSE.equals(serviceCode) || !key().equals(context.businessType())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "当前单据未获授权生成差旅报销草稿");
        }
        // 流程填写的 ID 仅用于核对，不能用来选择其他人的出差申请或替换当前审批轮次。
        if (!context.businessId().toString().equals(inputs.get("travelId"))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "出差申请 ID 必须与当前流程来源一致");
        }
        var source = requireCurrent(context.businessId(), context.instanceId(), StandardBillStatus.SUBMITTED);
        if (!source.getOrgId().equals(context.orgId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "出差申请与当前流程的组织不一致");
        }
        return createExpense(source, context.triggerId()).getId().toString();
    }

    private static LocalDate date(Object value, String label) {
        if (value instanceof String text && text.length() == 10) {
            try {
                return LocalDate.parse(text);
            } catch (DateTimeParseException failure) {
                throw new BizException(ResultEnum.PARAM_ERROR, label + "不是有效日期");
            }
        }
        throw new BizException(ResultEnum.PARAM_ERROR, label + "须使用 YYYY-MM-DD 格式");
    }

    @Override
    public String executeReleasedService(Long businessId, Long instanceId, String serviceCode, Long triggerId) {
        if (!CREATE_EXPENSE.equals(serviceCode)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "出差申请未授权调用该业务服务");
        }
        var source = requireCurrent(businessId, instanceId, StandardBillStatus.AUDITED);
        if (!Outcome.APPROVED.name().equals(source.getLastOutcome())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "来源审批尚未通过");
        }
        return createExpense(source, triggerId).getNumber();
    }

    private ExpenseEntity createExpense(TravelEntity source, Long triggerId) {
        // 持有来源锁后核实唯一来源关系。重放只返回既有回执，不占新号、不覆盖已补录的费用。
        var existing = expenseMapper.selectOne(new LambdaQueryWrapper<ExpenseEntity>().eq(ExpenseEntity::getSourceId, source.getId()).eq(ExpenseEntity::getSourceInstanceId, source.getCurrentInstanceId()));
        if (existing != null) {
            if (!source.getOrgId().equals(existing.getOrgId())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "报销草稿来源组织不匹配");
            }
            return existing;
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
        return draft;
    }

    private TravelEntity requireCurrent(Long id, Long instanceId, StandardBillStatus status) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("出差审批与草稿生成要求流程事务");
        }
        var source = mapper.selectOne(new LambdaQueryWrapper<TravelEntity>().eq(TravelEntity::getId, id).last("FOR UPDATE"));
        if (source == null || !status.getValue().equals(source.getBillStatus()) || instanceId == null || !instanceId.equals(source.getCurrentInstanceId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "出差申请状态或审批轮次不符");
        }
        return source;
    }
}
