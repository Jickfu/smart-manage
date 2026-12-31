package sm.domain.sys.development.billdesign.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.system.workflow.WorkflowReadiness;
import sm.system.workflow.WorkflowReadiness.Coverage;
import sm.system.workflow.WorkflowReadiness.TargetCheck;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 按冻结的流程服务检查依赖。当前转换规则可能已经重发，不能用它替代流程中绑定的版本。 */
@Component
@RequiredArgsConstructor
class BillWorkflowReadiness {
    private final ObjectProvider<WorkflowReadiness> approvals;
    private final BillWorkflowDispatcher dispatcher;
    private final BillObjectDefinitions definitions;

    WorkflowReadiness requireAvailable() {
        var workflow = approvals.getIfAvailable();
        check(workflow != null, "未装配工作流，必审单据只能暂存");
        return workflow;
    }

    Coverage inspect(String key, int version, Long orgId) {
        return requireAvailable().inspect(key, version, orgId, targets(key, version, false));
    }

    void verify(String key, int version) {
        requireAvailable().lockAndInspect(key, version, targets(key, version, true));
    }

    private TargetCheck targets(String key, int version, boolean lock) {
        // 只解析本单据自动节点依赖，不执行服务，不登记实例占用。
        return service -> currentTarget(key, dispatcher.require(key, version, service).validateSubmission(key, version, service), lock);
    }

    private String currentTarget(String source, BillDescriptor target, boolean lock) {
        check(target != null && "METADATA".equals(target.definitionSource()), "未找到流程服务所需的目标单据定义");
        var current = definitions.describeReference(source, target.objectKey(), lock);
        check(current.version() == target.version(), "转换目标单据已变更，请核对规则及流程版本：" + target.name());
        return target.objectKey();
    }
}
