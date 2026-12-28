package sm.domain.demo.office.travel.service;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import sm.domain.demo.common.BillSnapshotReader;
import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.common.OfficeWorkflow;
import sm.domain.demo.office.common.model.vo.OfficeApplicationSummaryVO;
import sm.domain.demo.office.travel.converter.TravelConverter;
import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.domain.demo.office.travel.mapper.TravelCostMapper;
import sm.domain.demo.office.travel.mapper.TravelMapper;
import sm.domain.demo.office.travel.model.entity.ExpenseEntity;
import sm.domain.demo.office.travel.model.entity.TravelCostEntity;
import sm.domain.demo.office.travel.model.entity.TravelEntity;
import sm.domain.demo.office.travel.model.form.ExpenseListForm;
import sm.domain.demo.office.travel.model.form.ExpenseSaveForm;
import sm.domain.demo.office.travel.model.form.TravelSaveForm;
import sm.domain.demo.office.travel.model.form.TravelSnapshotForm;
import sm.domain.demo.office.travel.model.form.TravelSubmitForm;
import sm.domain.demo.office.travel.model.vo.ExpenseDetailVO;
import sm.domain.demo.office.travel.model.vo.TravelCostVO;
import sm.domain.demo.office.travel.model.vo.TravelDetailVO;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.system.aop.log.BizLog;
import sm.system.form.PageForm;
import sm.system.response.PageData;
import sm.system.workflow.WorkflowSubmission;

/** 申请与报销保留各自的功能权限和数据范围。 */
@Service
@RequiredArgsConstructor
public class TravelService {
    private final TravelMapper travel;
    private final ExpenseMapper expense;
    private final TravelCostMapper costs;
    private final TravelResource travelResource;
    private final ExpenseResource expenseResource;
    private final TravelConverter converter;
    private final TravelTxService transactions;
    private final AttachmentGateway attachments;
    private final ObjectProvider<WorkflowSubmission> provider;
    private final ObjectMapper json;
    private final OfficeReferenceReader references;
    private final BillSnapshotReader snapshotReader;

    public OfficeApplicationSummaryVO homeSummary() {
        // 首页与列表使用同一查看范围，不能按当前页或申请人单独推算总数。
        var query = new LambdaQueryWrapper<TravelEntity>();
        travelResource.apply(query);
        return travel.selectHomeSummary(query);
    }

    public PageData<TravelDetailVO> listPage(PageForm form) {
        var query = new LambdaQueryWrapper<TravelEntity>()
                .select(TravelEntity::getId, TravelEntity::getNumber, TravelEntity::getOrgId, TravelEntity::getApplicantId,
                        TravelEntity::getDeparture, TravelEntity::getDestination, TravelEntity::getReason,
                        TravelEntity::getStartDate, TravelEntity::getEndDate, TravelEntity::getEstimatedAmount,
                        TravelEntity::getBillStatus, TravelEntity::getCurrentInstanceId, TravelEntity::getLastOutcome)
                .orderByDesc(TravelEntity::getId);
        travelResource.apply(query);
        var page = travel.selectPage(Page.of(form.getPageNum(), form.getPageSize()), query);
        var records = page.getRecords().stream().map(converter::toDetailVO).toList();
        references.applications(TravelResource.TYPE, records);
        return PageData.of(page.getTotal(), page.getCurrent(), page.getSize(), records);
    }

    public PageData<ExpenseDetailVO> expenses(ExpenseListForm form) {
        var query = new LambdaQueryWrapper<ExpenseEntity>().orderByDesc(ExpenseEntity::getId);
        query.eq(form.getSourceId() != null, ExpenseEntity::getSourceId, form.getSourceId());
        query.eq(form.getSourceInstanceId() != null, ExpenseEntity::getSourceInstanceId, form.getSourceInstanceId());
        if (form.getSourceNumber() != null && !form.getSourceNumber().isBlank()) {
            query.eq(ExpenseEntity::getSourceNumber, form.getSourceNumber().trim());
        }
        expenseResource.apply(query);
        var page = expense.selectPage(Page.of(form.getPageNum(), form.getPageSize()), query);
        var records = page.getRecords().stream().map(converter::toDetailVO).toList();
        references.names(records);
        return PageData.of(page.getTotal(), page.getCurrent(), page.getSize(), records);
    }

    public TravelDetailVO detail(Long id) {
        return snapshotReader.read(() -> readTravel(id));
    }

    private TravelDetailVO readTravel(Long id) {
        var source = travel.selectById(id);
        travelResource.require(source, "VIEW");
        var detail = converter.toDetailVO(source);
        references.applications(TravelResource.TYPE, List.of(detail));
        detail.setEntries(entries(id, "TRAVEL"));
        return detail;
    }

    public ExpenseDetailVO expenseDetail(Long id) {
        return snapshotReader.read(() -> readExpense(id));
    }

    private ExpenseDetailVO readExpense(Long id) {
        var draft = expense.selectById(id);
        expenseResource.require(draft, "VIEW");
        var detail = converter.toDetailVO(draft);
        references.names(List.of(detail));
        detail.setEntries(entries(id, "EXPENSE"));
        detail.setAttachments(attachments.listByBiz(ExpenseResource.TYPE, id.toString()));
        return detail;
    }

    private List<TravelCostVO> entries(Long id, String kind) {
        return costs.selectList(new LambdaQueryWrapper<TravelCostEntity>().eq(TravelCostEntity::getParentId, id).eq(TravelCostEntity::getBillKind, kind).orderByAsc(TravelCostEntity::getSort)).stream().map(converter::toCostVO).toList();
    }

    public TravelDetailVO approvalDetail(TravelSnapshotForm form) {
        return json.readValue(OfficeWorkflow.require(provider).snapshot(TravelResource.TYPE, form.id(), form.instanceId()), TravelDetailVO.class);
    }

    public List<WorkflowSubmission.Round> workflowRounds(Long id) {
        travelResource.require(travel.selectById(id), "VIEW");
        return OfficeWorkflow.require(provider).listBusinessRounds(TravelResource.TYPE, id);
    }

    public TravelDetailVO businessApprovalDetail(TravelSnapshotForm form) {
        travelResource.require(travel.selectById(form.id()), "VIEW");
        return approvalDetail(form);
    }

    @BizLog(value = "保存出差申请", recordRequest = false)
    public Long save(TravelSaveForm form) {
        return transactions.save(form);
    }

    @BizLog(value = "提交出差申请", recordRequest = false)
    public Long submit(TravelSubmitForm form) {
        return transactions.submit(form);
    }

    @BizLog(value = "补录差旅报销单", recordRequest = false)
    public Long saveExpense(ExpenseSaveForm form) {
        return transactions.saveExpense(form);
    }
}
