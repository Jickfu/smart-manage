package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillApprovalForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;
import sm.system.workflow.WorkflowSubmission;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 必审单据的提交、审批材料和历史入口。由运行时服务开启与业务写入相同的事务。 */
@Component
@RequiredArgsConstructor
class BillApprovals {
    private final ObjectProvider<WorkflowSubmission> submission;
    private final BillRuntimeReader reader;
    private final BillTableStore tables;
    private final BillApprovalStore store;
    private final BillReferences references;
    private final BillAttachments attachments;
    private final JsonMapper json;

    private WorkflowSubmission workflow() {
        var workflow = submission.getIfAvailable();
        check(workflow != null, "未安装工作流，必审单据可暂存，暂不能提交或查看流程");
        return workflow;
    }

    record Submission(WorkflowSubmission workflow, String digest, Long existingId) {
    }

    Submission prepare(Access access, BillSaveForm form) {
        check(form.requestId() != null, "审批提交缺少请求标识");
        var workflow = workflow();
        String digest = WorkflowSubmission.fingerprint(form);
        var previous = workflow.findSubmission(form.requestId(), digest);
        if (previous != null) {
            check(form.objectKey().equals(previous.businessType()) && (form.id() == null || form.id().equals(previous.businessId())),
                    "提交请求标识与单据不匹配");
            tables.requireWriteAccess(access.model(), access.orgId(), access.userId(), previous.businessId(), true);
        }
        return new Submission(workflow, digest, previous == null ? null : previous.businessId());
    }

    void start(Access access, BillSaveForm form, long id, Submission prepared) {
        // 只冻结经过写前处理且实际入库的整单，包含分录真实标识和当时的引用显示名。
        var stored = tables.detail(access.model(), access.orgId(), access.userId(), id);
        var record = attachments.snapshot(access, references.decorate(access.model(), List.of(stored), access.orgId()).getFirst());
        var snapshot = new BillApprovalVO(access.version(), BillPageProjection.approval(access.model()), record);
        var variables = BillWorkflowFields.from(access.model()).variables(record);
        Long instanceId = prepared.workflow().submit(new WorkflowSubmission.Command(form.objectKey(), id, record.number(),
                access.orgId(), access.userId(), form.requestId(), prepared.digest(), json.writeValueAsString(snapshot), variables));
        check(instanceId != null && instanceId > 0, "未取得有效的审批实例");
        store.bind(access, id, instanceId);
        attachments.retain(access, record, instanceId);
    }

    private Access requireOriginal(String key, Long id) {
        check(id != null, "缺少单据标识");
        var access = reader.access(key, null, "detail");
        check(access.model().workflowEnabled(), "该单据未启用审批");
        tables.header(access.model(), access.orgId(), access.userId(), id);
        return access;
    }

    List<WorkflowSubmission.Round> rounds(String key, Long id) {
        var access = requireOriginal(key, id);
        // 原单列表隐藏实例时也不暴露审批节点和轮次。工作流参与人仍按独立入口读取本轮材料。
        return store.canListRounds(access, id) ? workflow().listBusinessRounds(key, id) : List.of();
    }

    BillApprovalVO snapshot(BillApprovalForm form, boolean fromOriginal) {
        check(BillChecks.designKey(form.objectKey()) && form.id() != null && form.instanceId() != null, "请指定单据及审批轮次");
        if (fromOriginal) {
            requireOriginal(form.objectKey(), form.id());
        }
        // 审批入口只认工作流的轮次参与权限；不能把任意代码单据的材料作为设计单据反序列化。
        String raw = workflow().snapshot(form.objectKey(), form.id(), form.instanceId());
        check(store.submitted(form.objectKey(), form.id()), "未找到该单据的审批记录");
        var snapshot = json.readValue(raw, BillApprovalVO.class);
        check(form.objectKey().equals(snapshot.definition().objectKey()) && form.id().equals(snapshot.record().id()), "审批材料与单据不匹配");
        return reader.historical(snapshot);
    }
}
