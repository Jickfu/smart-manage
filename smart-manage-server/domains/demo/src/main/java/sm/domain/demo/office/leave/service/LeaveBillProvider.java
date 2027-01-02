package sm.domain.demo.office.leave.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.validation.Validator;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.form.LeaveSaveForm;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillPreparation;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.contract.CodeBillPreparation;
import sm.domain.sys.development.billdesign.contract.CodeBillReferences;
import sm.domain.sys.development.billdesign.contract.CodeReferenceNumbers;
import sm.domain.sys.development.billexchange.contract.CodeBillExchange;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatus;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 请假业务对象公开授权查询、读取、引用、新增草稿和批量交换，审批和附件仍由原生请假命令处理。 */
@Component
@RequiredArgsConstructor
class LeaveBillProvider implements CodeBillReferences, CodeBillPreparation, CodeBillExchange, CodeReferenceNumbers {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private static final Set<String> DRAFT_FIELDS = Set.of("leaveType", "startTime", "endTime", "days", "reason");

    private final LeaveMapper mapper;
    private final LeaveDataScope dataScope;
    private final CurrentUserContext currentUser;
    private final UserReferenceReader users;
    private final LeaveWriter writer;
    private final Validator validator;

    @Override
    public String objectKey() {
        return LeaveResourceRegistration.BUSINESS_TYPE;
    }

    @Override
    public void requireImport() {
        StpUtil.checkPermission(LeavePermission.IMPORT);
    }

    @Override
    public void requireExport() {
        StpUtil.checkPermission(LeavePermission.EXPORT);
    }

    @Override
    public void requireTemplateColumns() {
        if (!StpUtil.hasPermission(LeavePermission.EXPORT)) {
            requireImport();
        }
    }

    @Override
    public List<BillDocument> exportDocuments(List<Long> ids, int limit) {
        requireExport();
        requireDocumentAccess();
        var visible = documentProjection(new LambdaQueryWrapper<LeaveEntity>()).in(ids != null, LeaveEntity::getId, ids).orderByDesc(LeaveEntity::getId);
        dataScope.apply(visible, "VIEW");
        var page = mapper.selectPage(Page.of(1, limit + 1L, false), visible);
        if (page.getRecords().size() > limit) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请假记录超过导出上限，请勾选部分单据");
        }
        // 整批只查一次申请人，导出使用列表的 VIEW 范围。转换和新增仍限当前组织。
        var applicants = users.findByIds(page.getRecords().stream().map(LeaveEntity::getApplicantId).distinct().toList());
        return page.getRecords().stream().map(entity -> new BillDocument(header(entity), data(entity, applicants.get(entity.getApplicantId())), Map.of())).toList();
    }

    @Override
    public Class<?> type() {
        return LeaveEntity.class;
    }

    @Override
    public void requireAccess(BillDescriptor.Operation operation) {
        if (operation == BillDescriptor.Operation.CREATE_DRAFT) {
            requireDraftAccess();
            // 下推需要创建并返回本人新单。预选时确认在当前组织能保存且能读回，实际保存仍走原命令。
            var candidate = ownApplication();
            dataScope.requireAllowed(candidate, "SAVE");
            dataScope.requireAllowed(candidate, "VIEW");
        } else if (operation == BillDescriptor.Operation.READ) {
            requireDocumentAccess();
        } else {
            throw new BizException(ResultEnum.PARAM_ERROR, "请假单据只支持按读取或新增草稿核验权限");
        }
    }

    private LeaveEntity ownApplication() {
        var candidate = new LeaveEntity();
        candidate.setApplicantId(currentUser.getUserId());
        candidate.setOrgId(currentUser.getOrgId());
        return candidate;
    }

    @Override
    public Map<Long, BillLookup.Item> lookup(Set<Long> ids) {
        requireDocumentAccess();
        var query = visibleApplications().in(LeaveEntity::getId, ids)
                .select(LeaveEntity::getId, LeaveEntity::getNumber, LeaveEntity::getApplicantId, LeaveEntity::getBillStatus);
        // 查询已限定当前组织，只有本人申请才可能可编辑。本人在该组织的保存范围只需解析一次。
        var own = ownApplication();
        boolean canSave = StpUtil.hasPermission(LeavePermission.SAVE) && dataScope.allows(own, "SAVE");
        return mapper.selectList(query).stream().collect(Collectors.toUnmodifiableMap(LeaveEntity::getId,
                item -> new BillLookup.Item(item.getNumber(), canSave && own.getApplicantId().equals(item.getApplicantId()) && BILL_STATUS_POLICY.isEditable(item.getBillStatus()), item.getBillStatus(), StandardBillStatus.SUBMITTED.getValue().equals(item.getBillStatus()))));
    }

    @Override
    public BillPage query(BillQuery query) {
        requireListAccess();
        var visible = visibleApplications()
                .select(LeaveEntity::getId, LeaveEntity::getVersion, LeaveEntity::getNumber, LeaveEntity::getBizDate, LeaveEntity::getBillStatus)
                .eq(query.number() != null, LeaveEntity::getNumber, query.number())
                .orderByDesc(LeaveEntity::getId);
        var page = mapper.selectPage(Page.of(query.pageNum(), query.pageSize()), visible);
        return new BillPage(page.getTotal(), page.getRecords().stream().map(LeaveBillProvider::header).toList());
    }

    @Override
    public BillDocument read(long id) {
        requireAccess(BillDescriptor.Operation.READ);
        // 当前操作读到的源单在外层事务结束前不得被并发修改。先按组织和数据范围过滤再锁行。
        var entity = mapper.selectOne(documentProjection(visibleApplications()).eq(LeaveEntity::getId, id).last("FOR SHARE"));
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "请假申请不存在或不可见");
        }
        return new BillDocument(header(entity), data(entity), Map.of());
    }

    private static LambdaQueryWrapper<LeaveEntity> documentProjection(LambdaQueryWrapper<LeaveEntity> query) {
        return query.select(LeaveEntity::getId, LeaveEntity::getVersion, LeaveEntity::getNumber, LeaveEntity::getBizDate, LeaveEntity::getBillStatus,
                LeaveEntity::getApplicantId, LeaveEntity::getLeaveType, LeaveEntity::getStartTime, LeaveEntity::getEndTime,
                LeaveEntity::getDays, LeaveEntity::getReason);
    }

    private BillDocument.Data data(LeaveEntity entity) {
        Long applicantId = entity.getApplicantId();
        return data(entity, users.findByIds(List.of(applicantId)).get(applicantId));
    }

    private static BillDocument.Data data(LeaveEntity entity, UserReference applicant) {
        Long applicantId = entity.getApplicantId();
        var reference = applicant == null
                ? new BillDocument.Reference(applicantId, null, null)
                : new BillDocument.Reference(applicant.id(), applicant.number(), applicant.name());
        return new BillDocument.Data(Map.of(
                "applicantId", applicantId.toString(),
                "leaveType", entity.getLeaveType(),
                "startTime", entity.getStartTime().toString(),
                "endTime", entity.getEndTime().toString(),
                "days", entity.getDays().toPlainString(),
                "reason", entity.getReason()), Map.of("applicantId", List.of(reference)));
    }

    @Override
    public BillPreparation prepareDraft(BillDraft draft) {
        var entity = writer.prepare(draftForm(draft), "SAVE");
        return new BillPreparation(data(entity), Map.of(), List.of());
    }

    @Override
    public long createDraft(BillDraft draft) {
        return writer.saveAggregate(draftForm(draft), "SAVE").entity().getId();
    }

    private LeaveSaveForm draftForm(BillDraft draft) {
        requireDraftAccess();
        var values = draft.values();
        if (!draft.entries().isEmpty() || !DRAFT_FIELDS.equals(values.keySet())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请假草稿只接受请假类型、开始时间、结束时间、天数和事由");
        }
        var form = new LeaveSaveForm();
        form.setClientKey(UUID.randomUUID().toString());
        form.setExpectedOrgId(draft.expectedOrgId());
        form.setBizDate(draft.bizDate());
        form.setLeaveType(text(values, "leaveType"));
        form.setReason(text(values, "reason"));
        try {
            form.setStartTime(LocalDateTime.parse(text(values, "startTime")));
            form.setEndTime(LocalDateTime.parse(text(values, "endTime")));
            form.setDays(new BigDecimal(text(values, "days")));
        } catch (DateTimeParseException | NumberFormatException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请假时间或天数格式不正确");
        }
        // 业务对象调用不经过 MVC 的 @Valid，沿用原生请假表单的假别、精度和长度约束。
        var violations = validator.validate(form);
        if (!violations.isEmpty()) {
            var violation = violations.iterator().next();
            throw new BizException(ResultEnum.PARAM_ERROR, "请假草稿字段不合法：" + violation.getPropertyPath());
        }
        return form;
    }

    @Override
    public Map<String, Long> resolveNumbers(BillObjectRef ref, Set<String> numbers) {
        requireDocumentAccess();
        if (numbers.isEmpty()) {
            return Map.of();
        }
        var records = mapper.selectList(visibleApplications().in(LeaveEntity::getNumber, numbers)
                .select(LeaveEntity::getId, LeaveEntity::getNumber));
        return records.stream().collect(Collectors.toUnmodifiableMap(LeaveEntity::getNumber, LeaveEntity::getId));
    }

    @Override
    public BillReferencePage references(BillObjectRef ref, BillReferenceQuery query) {
        requireDocumentAccess();
        boolean batch = query.coversIds();
        var page = Page.<Map<String, Object>>of(query.pageNum(), query.pageSize(), !batch);
        var ids = query.ids() == null ? null : query.ids().toArray(Long[]::new);
        var rows = mapper.selectReferences(page, visibleApplications(), ref, query, ids);
        var items = rows.stream().map(row -> {
            var values = new LinkedHashMap<String, String>();
            for (int index = 0; index < ref.properties().size(); index++) {
                values.put(ref.properties().get(index).id(), (String) row.get("item_" + index));
            }
            return new BillReferencePage.Item((long) row.get("id"), (String) row.get("number"), (String) row.get("ref_name"), values);
        }).toList();
        return new BillReferencePage(batch ? items.size() : page.getTotal(), items);
    }

    private LambdaQueryWrapper<LeaveEntity> visibleApplications() {
        // 业务对象查询、整单读取与引用投影复用同一组组织和数据范围条件。
        var scope = new LambdaQueryWrapper<LeaveEntity>().eq(LeaveEntity::getOrgId, currentUser.getOrgId());
        dataScope.apply(scope, "VIEW");
        return scope;
    }

    private static BillPage.Item header(LeaveEntity entity) {
        return new BillPage.Item(entity.getId(), entity.getVersion(), entity.getNumber(), entity.getBizDate(), entity.getBillStatus());
    }

    private static void requireListAccess() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("请假单据操作必须参与调用方事务");
        }
        StpUtil.checkPermission(LeavePermission.LIST);
    }

    private static void requireDraftAccess() {
        requireDocumentAccess();
        StpUtil.checkPermission(LeavePermission.SAVE);
    }

    private static void requireDocumentAccess() {
        requireListAccess();
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("锁定请假源单和生成草稿需要可写事务");
        }
        StpUtil.checkPermission(LeavePermission.DETAIL);
    }

    private static String text(Map<String, Object> values, String key) {
        if (values.get(key) instanceof String value) {
            return value;
        }
        throw new BizException(ResultEnum.PARAM_ERROR, "请假草稿字段应为文本：" + key);
    }
}
