package sm.domain.demo.office.travel.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import sm.domain.demo.common.BillNumber;
import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.common.OfficeWorkflow;
import sm.domain.demo.office.travel.converter.TravelConverter;
import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.domain.demo.office.travel.mapper.TravelCostMapper;
import sm.domain.demo.office.travel.mapper.TravelMapper;
import sm.domain.demo.office.travel.model.entity.ExpenseEntity;
import sm.domain.demo.office.travel.model.entity.TravelCostEntity;
import sm.domain.demo.office.travel.model.entity.TravelEntity;
import sm.domain.demo.office.travel.model.form.ExpenseSaveForm;
import sm.domain.demo.office.travel.model.form.TravelCostForm;
import sm.domain.demo.office.travel.model.form.TravelSaveForm;
import sm.domain.demo.office.travel.model.form.TravelSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowSubmission;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class TravelTxService {
    private static final BillStatusPolicy STATUS = BillStatusPolicy.standard();
    private final TravelMapper travel;
    private final ExpenseMapper expense;
    private final TravelCostMapper costs;
    private final TravelResource travelResource;
    private final ExpenseResource expenseResource;
    private final CurrentUserContext user;
    private final NumberGenerator numbers;
    private final TravelConverter converter;
    private final AttachmentGateway attachments;
    private final ObjectProvider<WorkflowSubmission> provider;
    private final ObjectMapper json;
    private final OfficeReferenceReader references;

    Long save(TravelSaveForm form) {
        return saveSource(form, "SAVE").getId();
    }

    Long submit(TravelSubmitForm form) {
        var workflow = OfficeWorkflow.require(provider);
        travel.lockSubmission(form.getRequestId().toString());
        var digest = OfficeWorkflow.fingerprint(form);
        var previous = workflow.findSubmission(form.getRequestId(), digest);
        if (previous != null) {
            var source = travel.selectById(previous.businessId());
            travelResource.require(source, "SUBMIT");
            if (!TravelResource.TYPE.equals(previous.businessType()) || !source.getApplicantId().equals(user.getUserId()) || !source.getClientKey().equals(form.getClientKey().toString()) || form.getId() != null && !form.getId().equals(source.getId())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "该请求与原出差审批不一致");
            }
            return source.getId();
        }
        var source = saveSource(form, "SUBMIT");
        source.setBillStatus(STATUS.transition(StandardBillStatusAction.SUBMIT, source.getBillStatus()));
        source.setLastOutcome(null);
        var snapshot = converter.toDetailVO(source);
        // 冻结本轮实际显示值，不向审批人传递原单的编辑标识。
        references.names(java.util.List.of(snapshot));
        snapshot.setClientKey(null);
        snapshot.setVersion(null);
        snapshot.setCurrentInstanceId(null);
        snapshot.setEntries(costs.selectList(new LambdaQueryWrapper<TravelCostEntity>().eq(TravelCostEntity::getParentId, source.getId()).eq(TravelCostEntity::getBillKind, "TRAVEL").orderByAsc(TravelCostEntity::getSort)).stream().map(converter::toCostVO).toList());
        var variables = Map.<String, Object>of("estimatedAmount", source.getEstimatedAmount().toPlainString(), "departure", source.getDeparture(), "destination", source.getDestination(),
                "travel.id", source.getId().toString(), "travel.startDate", source.getStartDate().toString(), "travel.endDate", source.getEndDate().toString(),
                "entries", snapshot.getEntries().stream().map(row -> Map.of("item", row.getItem(), "costDate", row.getCostDate().toString(), "amount", row.getAmount())).toList());
        Long instanceId = workflow.submit(new WorkflowSubmission.Command(TravelResource.TYPE, source.getId(), source.getNumber(), source.getOrgId(), source.getApplicantId(), form.getRequestId(), digest, json.writeValueAsString(snapshot), variables));
        source.setCurrentInstanceId(instanceId);
        if (travel.updateById(source) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "出差申请提交冲突");
        }
        return source.getId();
    }

    private TravelEntity saveSource(TravelSaveForm form, String action) {
        if (form.getEndDate().isBefore(form.getStartDate())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "出差结束日期不得早于开始日期");
        }
        TravelEntity entity;
        if (form.getId() == null) {
            Long orgId = user.getOrgId();
            if (!orgId.equals(form.getExpectedOrgId())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "当前组织已变化，请切回原组织或重新新建");
            }
            entity = new TravelEntity();
            entity.setOrgId(orgId);
            entity.setApplicantId(user.getUserId());
            entity.setClientKey(form.getClientKey().toString());
            entity.setBillStatus(STATUS.initialStatus());
            entity.setVersion(0);
        } else {
            entity = travel.selectOne(new LambdaQueryWrapper<TravelEntity>().eq(TravelEntity::getId, form.getId()).last("FOR UPDATE"));
        }
        // 已有单据先按锁定后的归属复核权限，新单无权时不进入组织取号流程。
        travelResource.require(entity, action);
        if (form.getId() != null) {
            if (!entity.getApplicantId().equals(user.getUserId())) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "只能修改本人的出差申请");
            }
            if (!Objects.equals(form.getVersion(), entity.getVersion()) || !Objects.equals(entity.getClientKey(), form.getClientKey().toString())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "出差申请已变化，请刷新");
            }
            STATUS.requireEditable(entity.getBillStatus());
        }
        entity.setBizDate(form.getBizDate());
        entity.setDeparture(form.getDeparture().trim());
        entity.setDestination(form.getDestination().trim());
        entity.setReason(form.getReason().trim());
        entity.setStartDate(form.getStartDate());
        entity.setEndDate(form.getEndDate());
        entity.setEstimatedAmount(total(form.getEntries()));
        if (form.getId() == null) {
            entity.setNumber(BillNumber.nextAvailable(numbers, TravelNumberReferenceProvider.REFERENCE,
                    NumberGenerationContext.forOrganization(entity.getOrgId(), form.getBizDate()),
                    candidate -> travel.exists(new LambdaQueryWrapper<TravelEntity>()
                            .eq(TravelEntity::getOrgId, entity.getOrgId())
                            .eq(TravelEntity::getNumber, candidate))));
        }
        int changed = form.getId() == null ? travel.insert(entity) : travel.updateById(entity);
        if (changed != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "保存出差申请失败");
        }
        replaceCosts("TRAVEL", entity.getId(), form.getEntries());
        return entity;
    }

    Long saveExpense(ExpenseSaveForm form) {
        var draft = expense.selectOne(new LambdaQueryWrapper<ExpenseEntity>().eq(ExpenseEntity::getId, form.getId()).last("FOR UPDATE"));
        expenseResource.require(draft, "SAVE");
        STATUS.requireEditable(draft.getBillStatus());
        if (!Objects.equals(draft.getVersion(), form.getVersion())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "报销草稿已变化，请重新加载");
        }
        draft.setActualAmount(total(form.getEntries()));
        if (expense.updateById(draft) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "保存差旅报销单失败");
        }
        replaceCosts("EXPENSE", draft.getId(), form.getEntries());
        if (!form.getAttachmentIds().isEmpty()) {
            var promote = new AttachmentPromoteCommand();
            promote.setBizType(ExpenseResource.TYPE);
            promote.setBizId(draft.getId().toString());
            promote.setAttachmentIds(form.getAttachmentIds().stream().distinct().toList());
            promote.setUploadSessions(form.getAttachmentUploadSessions());
            try {
                attachments.promoteForAggregate(promote);
            } catch (IOException failure) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "确认票据失败");
            }
        }
        return draft.getId();
    }

    static BigDecimal total(List<TravelCostForm> rows) {
        BigDecimal result = BigDecimal.ZERO;
        for (var row : rows) {
            BigDecimal amount = new BigDecimal(row.getAmount());
            if (amount.signum() <= 0) {
                throw new BizException(ResultEnum.PARAM_ERROR, "费用必须大于零");
            }
            result = result.add(amount);
        }
        return result;
    }

    private void replaceCosts(String kind, Long id, List<TravelCostForm> rows) {
        costs.delete(new LambdaQueryWrapper<TravelCostEntity>().eq(TravelCostEntity::getParentId, id).eq(TravelCostEntity::getBillKind, kind));
        int sort = 0;
        for (var row : rows) {
            var cost = new TravelCostEntity();
            cost.setParentId(id);
            cost.setBillKind(kind);
            cost.setSort(++sort);
            cost.setItem(row.getItem().trim());
            cost.setCostDate(row.getCostDate());
            cost.setAmount(new BigDecimal(row.getAmount()));
            if (costs.insert(cost) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "费用明细保存失败");
            }
        }
    }
}
