package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;

import sm.system.workflow.WorkflowBusiness;

/** 已发布单据的服务扩展。目录只列当前版本，实例按发布时绑定的服务版本运行。 */
public interface BillWorkflowServices {
    /** 同次目录读取只查询一次各源单可用的私有服务，按源单键分组。 */
    Map<String, List<WorkflowBusiness.BusinessService>> services(Map<String, Integer> sourceVersions);

    WorkflowBusiness.BusinessService releasedService(String objectKey, int definitionVersion, String code, String revision);

    /** 仅在新提交时核验外部依赖。已运行的实例仍可撤回、终止。 */
    BillDescriptor validateSubmission(String objectKey, int definitionVersion, WorkflowBusiness.BusinessService service);

    /** 调用方在原工作流事务内核对了活动轮次、申请人和组织，执行方仍须复核当前权限。 */
    Object execute(WorkflowBusiness.ServiceContext context, WorkflowBusiness.BusinessService service, Map<String, Object> inputs, Approval approval);

    record Approval(long orgId, long applicantId, int definitionVersion) {
    }
}
