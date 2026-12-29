package sm.domain.demo.office.leave.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.contract.CodeBillReferences;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 请假业务对象只公开授权查询、读取、引用与新增草稿，审批和附件仍由原生请假命令处理。 */
@Component
@RequiredArgsConstructor
class LeaveBillProvider implements CodeBillReferences {
    private static final Set<String> DRAFT_FIELDS = Set.of("leaveType", "startTime", "endTime", "days", "reason");

    private final LeaveMapper mapper;
    private final LeaveDataScope dataScope;
    private final CurrentUserContext currentUser;
    private final UserReferenceReader users;
    private final LeaveWriter writer;
    private final Validator validator;

    @Override
    public Class<?> type() {
        return LeaveEntity.class;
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
        requireDocumentAccess();
        // 当前操作读到的源单在外层事务结束前不得被并发修改。先按组织和数据范围过滤再锁行。
        var entity = mapper.selectOne(visibleApplications()
                .select(LeaveEntity::getId, LeaveEntity::getVersion, LeaveEntity::getNumber, LeaveEntity::getBizDate, LeaveEntity::getBillStatus,
                        LeaveEntity::getApplicantId, LeaveEntity::getLeaveType, LeaveEntity::getStartTime, LeaveEntity::getEndTime,
                        LeaveEntity::getDays, LeaveEntity::getReason)
                .eq(LeaveEntity::getId, id).last("FOR SHARE"));
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "请假申请不存在或不可见");
        }
        Long applicantId = entity.getApplicantId();
        var applicant = users.findByIds(List.of(applicantId)).get(applicantId);
        var reference = applicant == null
                ? new BillDocument.Reference(applicantId, null, null)
                : new BillDocument.Reference(applicant.id(), applicant.number(), applicant.name());
        var head = new BillDocument.Data(Map.of(
                "applicantId", applicantId.toString(),
                "leaveType", entity.getLeaveType(),
                "startTime", entity.getStartTime().toString(),
                "endTime", entity.getEndTime().toString(),
                "days", entity.getDays().toPlainString(),
                "reason", entity.getReason()), Map.of("applicantId", List.of(reference)));
        return new BillDocument(header(entity), head, Map.of());
    }

    @Override
    public long createDraft(BillDraft draft) {
        requireDocumentAccess();
        StpUtil.checkPermission(LeavePermission.SAVE);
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
        return writer.saveAggregate(form, "SAVE").entity().getId();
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
