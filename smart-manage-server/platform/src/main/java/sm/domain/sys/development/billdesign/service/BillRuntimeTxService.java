package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.domain.sys.development.billdesign.model.form.BillApprovalForm;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillTreeForm;
import sm.domain.sys.development.billdesign.model.form.MasterDataStateForm;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.system.response.PageData;
import sm.system.workflow.WorkflowSubmission;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

@Service
@Transactional(rollbackFor = Exception.class)
@RequiredArgsConstructor
class BillRuntimeTxService {
    private final BillRuntimeReader reader;
    private final MasterDataMaintenance masterData;
    private final BillTableStore tables;
    private final BillPlugins plugins;
    private final BillReferences references;
    private final BillRuntimeWriter writer;
    private final BillApprovals approvals;
    private final BillApprovalStore rounds;
    private final List<BillMutationListener> listeners;

    public BillRuntimeVO definition(BillCommandForm form) {
        var access = reader.access(form.objectKey(), null, "listPage");
        return new BillRuntimeVO(access.version(), access.orgId(), BillPageProjection.page(access.model()), access.permissions());
    }

    public PageData<BillRecordVO> listPage(BillListForm form) {
        var access = reader.request(form.getObjectKey(), form.getPublishedVersion(), "listPage");
        var group = form.getTreeNodeId() != null && access.model().hasMasterData() && access.model().masterData().grouped()
                ? masterData.groupModel(access.model())
                : null;
        var page = tables.listPage(access.model(), access.orgId(), access.userId(), form, group);
        var decorated = references.decorate(access.model(), page.getRecords(), access.orgId());
        return PageData.of(page.getTotal(), page.getPageNum(), page.getPageSize(), rounds.attach(access, decorated));
    }

    public BillRecordVO detail(BillCommandForm form) {
        check(form.id() != null, "缺少单据标识");
        var access = reader.request(form.objectKey(), form.publishedVersion(), "detail");
        var record = tables.detail(access.model(), access.orgId(), access.userId(), form.id());
        return rounds.attach(access, references.decorate(access.model(), List.of(record), access.orgId())).getFirst();
    }

    public List<WorkflowSubmission.Round> workflowRounds(BillCommandForm form) {
        return approvals.rounds(form.objectKey(), form.id());
    }

    public BillTreeVO tree(BillTreeForm form) {
        return references.tree(reader.request(form.objectKey(), form.publishedVersion(),
                form.fieldId() == null || Boolean.TRUE.equals(form.list()) ? "listPage" : "save"), form);
    }

    public String setEnabled(MasterDataStateForm form, boolean enabled) {
        var access = reader.request(form.objectKey(), form.publishedVersion(), enabled ? "enable" : "disable");
        masterData.setEnabled(access, form, enabled);
        return form.id().toString();
    }

    public BillApprovalVO approvalDetail(BillApprovalForm form, boolean fromOriginal) {
        return approvals.snapshot(form, fromOriginal);
    }

    public PageData<BillReferenceVO> referenceOptions(BillReferenceForm form) {
        var access = reader.request(form.getObjectKey(), form.getPublishedVersion(), "LIST".equals(form.getScope()) ? "listPage" : "save");
        return references.options(access.model(), form, access.orgId(), access.userId());
    }

    public String write(BillSaveForm form, boolean submit) {
        check(form.publishedVersion() != null, "请提供单据发布版本");
        var access = reader.access(form.objectKey(), null, submit ? "submit" : "save");
        if (submit && access.model().workflowEnabled()) {
            return Long.toString(approvals.submit(access, form));
        }
        BillChecks.current(form.publishedVersion().equals(access.version()));
        if (access.model().hasMasterData()) {
            masterData.beforeSave(access, form);
        }
        return Long.toString(writer.write(access, form, submit).id());
    }

    public String delete(BillCommandForm form) {
        check(form.id() != null && form.version() != null, "请提供单据标识与版本");
        var access = reader.request(form.objectKey(), form.publishedVersion(), "delete");
        var model = access.model();
        plugins.validate(model);
        var previous = tables.delete(model, access.orgId(), access.userId(), form.id(), form.version(), values -> {
            check(!model.workflowEnabled() || !rounds.submitted(model.objectKey(), form.id()), "已有审批记录的单据不能删除");
            plugins.invoke(model, access.version(), "delete.validate", form.id(), access.orgId(), access.userId(), values);
            listeners.forEach(listener -> listener.deleting(model.objectKey(), form.id(), access.orgId()));
        });
        plugins.invoke(model, access.version(), "delete.afterWrite", form.id(), access.orgId(), access.userId(), previous);
        return form.id().toString();
    }
}
