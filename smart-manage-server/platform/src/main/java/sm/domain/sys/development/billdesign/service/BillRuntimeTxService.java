package sm.domain.sys.development.billdesign.service;

import java.io.IOException;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.domain.sys.development.billdesign.model.form.BillApprovalForm;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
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
import sm.domain.sys.development.common.PluginActivity;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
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
    private final BillAttachments attachments;
    private final AttachmentGateway files;
    private final BillWriteRequests requests;
    private final BillApprovalStore rounds;
    private final List<BillMutationListener> listeners;

    public BillRuntimeVO definition(BillCommandForm form) {
        var access = reader.access(form.objectKey(), null, "listPage");
        return new BillRuntimeVO(access.version(), access.orgId(), BillPageProjection.page(access, plugins.commands), access.permissions());
    }

    public PageData<BillRecordVO> listPage(BillListForm form) {
        var access = reader.request(form.getObjectKey(), form.getPublishedVersion(), "listPage");
        boolean grouped = form.getTreeNodeId() != null && access.model().hasMasterData() && access.model().masterData().grouped();
        if (grouped) {
            access.fields().requireRead(access.model().masterData().groupFieldId());
        }
        var group = grouped ? masterData.groupModel(access.model()) : null;
        var page = tables.listPage(BillListFields.readable(access.model(), access.fields()), access.orgId(), access.userId(), form, group);
        return PageData.of(page.getTotal(), page.getPageNum(), page.getPageSize(), decorate(access, page.getRecords()));
    }

    private List<BillRecordVO> decorate(BillRuntimeReader.Access access, List<BillRecordVO> records) {
        var decorated = references.decorate(access.model(), records, access.orgId());
        return rounds.attach(access, tables.withRowActions(access, decorated));
    }

    public BillRecordVO detail(BillCommandForm form) {
        check(form.id() != null, "缺少单据标识");
        var access = reader.request(form.objectKey(), form.publishedVersion(), "detail");
        var record = tables.detail(access.model(), access.orgId(), access.userId(), form.id());
        // 列表查询已在生成 SQL 时裁剪列。详情只读原单一次，在批量引用回显前剔除不可见字段。
        var decorated = decorate(access, List.of(BillFieldSecurity.project(access, record))).getFirst();
        return attachments.detail(access, decorated).withLockedFields(writer.lockedFields(access, record.id()));
    }

    public List<WorkflowSubmission.Round> workflowRounds(BillCommandForm form) {
        return approvals.rounds(form.objectKey(), form.id());
    }

    public BillTreeVO tree(BillTreeForm form) {
        var access = reader.request(form.objectKey(), form.publishedVersion(), form.fieldId() == null || Boolean.TRUE.equals(form.list()) ? "listPage" : "save");
        if (form.fieldId() != null) {
            access.fields().requireRead(form.fieldId());
        }
        return references.tree(access, form);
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
        access.fields().requireRead(form.getFieldId());
        return references.options(access.model(), form, access.orgId(), access.userId());
    }

    public String write(BillSaveForm form, boolean submit) {
        check(form.publishedVersion() != null, "请提供单据发布版本");
        var access = reader.access(form.objectKey(), null, submit ? "submit" : "save");
        return Long.toString(requests.execute(access, form, submit, () -> persist(access, form, submit)));
    }

    private long persist(BillRuntimeReader.Access access, BillSaveForm form, boolean submit) {
        var approval = submit && access.model().workflowEnabled() ? approvals.prepare(access, form) : null;
        if (approval != null && approval.existingId() != null) {
            return approval.existingId();
        }
        BillChecks.current(form.publishedVersion().equals(access.version()));
        if (access.model().hasMasterData()) {
            masterData.beforeSave(access, form);
        }
        long id = writer.write(access, form, submit, billId -> saveAttachments(access, form, billId, submit)).id();
        if (approval != null) {
            approvals.start(access, form, id, approval);
        }
        return id;
    }

    /** 主单加锁写入后先确认附件，再执行反写、写后插件和审批快照。 */
    private void saveAttachments(BillRuntimeReader.Access access, BillSaveForm form, long id, boolean submit) {
        var change = attachments.selection(access, form, id, submit);
        if (change == null) {
            return;
        }
        var key = access.model().objectKey();
        try {
            if (!change.selected().isEmpty()) {
                var command = new AttachmentPromoteCommand();
                command.setBizType(key);
                command.setBizId(Long.toString(id));
                command.setAttachmentIds(form.attachmentIds());
                command.setUploadSessions(form.attachmentUploadSessions());
                files.promoteForAggregate(command);
            }
            attachments.replace(access, id, change);
            // 只清理本次取消且从未进入审批留档的文件。
            for (long removed : change.removed()) {
                files.deleteForAggregate(key, Long.toString(id), removed);
            }
        } catch (IOException failure) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "保存单据附件失败");
        }
    }

    /** 先锁定版本再调用处理器，连点或网络重试不能在同一版本重复执行。 */
    public String execute(BillExecuteForm form) {
        check(form.id() != null && form.version() != null && form.command() != null && form.command().matches("[a-z][a-z0-9_]{0,29}"), "请提供有效的单据、版本与操作编码");
        var access = reader.request(form.objectKey(), form.publishedVersion(), "command_" + form.command());
        check(Long.valueOf(access.orgId()).equals(form.expectedOrgId()), "当前组织已切换，请重新打开单据");
        var command = BillActions.custom(access.model()).stream().filter(item -> item.id().equals(form.command()) && Boolean.TRUE.equals(item.enabled())).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PERMISSION_ERROR, "该操作不可用"));
        tables.requireEditable(access.model(), access.orgId(), access.userId(), form.id(), form.version(), false);
        var record = tables.detail(access.model(), access.orgId(), access.userId(), form.id());
        var locked = writer.lockedFields(access, form.id());
        long start = System.nanoTime();
        boolean returned = false;
        BillSaveForm updated;
        try {
            updated = plugins.commands.apply(access, record, command, locked);
            returned = true;
        } finally {
            // 工作台反馈处理器本身的结果，后续保存仍可能因业务校验被拒绝。
            plugins.activity.record(new PluginActivity.Host(access.model().objectKey(), access.version()), "command:" + command.id(), System.nanoTime() - start, returned);
        }
        return Long.toString(persist(access, updated, false));
    }

    public String delete(BillCommandForm form) {
        check(form.id() != null && form.version() != null, "请提供单据标识与版本");
        var access = reader.request(form.objectKey(), form.publishedVersion(), "delete");
        var model = access.model();
        plugins.validate(model);
        var previous = tables.delete(model, access.orgId(), access.userId(), form.id(), form.version(), values -> {
            check(!model.workflowEnabled() || !rounds.submitted(model.objectKey(), form.id()), "已有审批记录的单据不能删除");
            plugins.invoke(access, "delete.validate", form.id(), values);
            if (model.attachments() != null) {
                attachments.clear(model.objectKey(), form.id());
                try {
                    files.deleteForAggregate(model.objectKey(), form.id().toString());
                } catch (IOException failure) {
                    throw new BizException(ResultEnum.PERSISTENCE_ERROR, "清理单据附件失败");
                }
            }
            listeners.forEach(listener -> listener.deleting(model.objectKey(), form.id(), access.orgId()));
        });
        plugins.invoke(access, "delete.afterWrite", form.id(), previous);
        return form.id().toString();
    }
}
