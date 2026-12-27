package sm.domain.demo.office.leave.service;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import sm.domain.demo.common.BillSnapshotReader;
import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.common.OfficeWorkflow;
import sm.domain.demo.office.common.model.vo.OfficeApplicationSummaryVO;
import sm.domain.demo.office.leave.converter.LeaveConverter;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentSnapshotMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentSnapshotEntity;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.form.LeaveApprovalDetailForm;
import sm.domain.demo.office.leave.model.form.LeaveDeleteForm;
import sm.domain.demo.office.leave.model.form.LeaveSaveForm;
import sm.domain.demo.office.leave.model.form.LeaveSubmitForm;
import sm.domain.demo.office.leave.model.vo.LeaveDetailVO;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.form.PageForm;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowSubmission;

@Service
@RequiredArgsConstructor
public class LeaveService {
    private final LeaveMapper mapper;
    private final LeaveAttachmentSnapshotMapper snapshots;
    private final LeaveConverter converter;
    private final LeaveDataScope dataScope;
    private final LeaveTxService transactions;
    private final AttachmentGateway attachments;
    private final org.springframework.beans.factory.ObjectProvider<WorkflowSubmission> submission;
    private final ObjectMapper json;
    private final OfficeReferenceReader references;
    private final BillSnapshotReader snapshotReader;

    public OfficeApplicationSummaryVO homeSummary() {
        // 首页与列表使用同一查看范围，不能按当前页或申请人单独推算总数。
        var query = new LambdaQueryWrapper<LeaveEntity>();
        dataScope.apply(query, "VIEW");
        return mapper.selectHomeSummary(query);
    }

    public PageData<LeaveDetailVO> listPage(PageForm form) {
        // 列表仅取显示、打开和删除所需字段，不暴露草稿编辑标识。
        var query = new LambdaQueryWrapper<LeaveEntity>()
                .select(LeaveEntity::getId, LeaveEntity::getNumber, LeaveEntity::getVersion, LeaveEntity::getOrgId,
                        LeaveEntity::getApplicantId, LeaveEntity::getStartTime, LeaveEntity::getEndTime,
                        LeaveEntity::getReason, LeaveEntity::getDays, LeaveEntity::getBillStatus,
                        LeaveEntity::getCurrentInstanceId, LeaveEntity::getLastOutcome)
                .orderByDesc(LeaveEntity::getId);
        dataScope.apply(query, "VIEW");
        var page = mapper.selectPage(Page.of(form.getPageNum(), form.getPageSize()), query);
        var records = page.getRecords().stream().map(converter::toDetailVO).toList();
        references.applications(LeaveResourceRegistration.BUSINESS_TYPE, records);
        return PageData.of(page.getTotal(), page.getCurrent(), page.getSize(), records);
    }

    public LeaveDetailVO detail(Long id) {
        return snapshotReader.read(() -> readLeave(id));
    }

    private LeaveDetailVO readLeave(Long id) {
        var detail = converter.toDetailVO(requireVisible(id));
        references.applications(LeaveResourceRegistration.BUSINESS_TYPE, List.of(detail));
        detail.setAttachments(attachments.listByBiz(LeaveResourceRegistration.RESOURCE_TYPE, id.toString()));
        var selected = detail.getAttachments().stream().map(AttachmentReference::getId).toList();
        if (!selected.isEmpty()) {
            detail.setRetainedAttachmentIds(snapshots.selectList(new LambdaQueryWrapper<LeaveAttachmentSnapshotEntity>()
                    .eq(LeaveAttachmentSnapshotEntity::getLeaveId, id).in(LeaveAttachmentSnapshotEntity::getAttachmentId, selected))
                    .stream().map(LeaveAttachmentSnapshotEntity::getAttachmentId).distinct().toList());
        }
        return detail;
    }

    private LeaveEntity requireVisible(Long id) {
        var entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "请假申请不存在");
        }
        dataScope.requireAllowed(entity, "VIEW");
        return entity;
    }

    public LeaveDetailVO approvalDetail(LeaveApprovalDetailForm form) {
        return json.readValue(OfficeWorkflow.require(submission).snapshot(LeaveResourceRegistration.BUSINESS_TYPE, form.id(), form.instanceId()), LeaveDetailVO.class);
    }

    public java.util.List<WorkflowSubmission.Round> workflowRounds(Long id) {
        // 业务入口先执行单据权限和 DataScope，再读取不含正文的工作流轮次。
        requireVisible(id);
        return OfficeWorkflow.require(submission).listBusinessRounds(LeaveResourceRegistration.BUSINESS_TYPE, id);
    }

    public LeaveDetailVO businessApprovalDetail(LeaveApprovalDetailForm form) {
        requireVisible(form.id());
        return approvalDetail(form);
    }

    @BizLog(value = "保存请假申请", recordRequest = false)
    public Long save(LeaveSaveForm form) {
        return transactions.save(form);
    }

    @BizLog(value = "提交请假申请", recordRequest = false)
    public Long submit(LeaveSubmitForm form) {
        return transactions.submit(form);
    }

    @BizLog("删除请假草稿")
    public void delete(LeaveDeleteForm form) {
        transactions.delete(form);
    }
}
