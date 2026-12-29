package sm.domain.demo.office.common;

import org.springframework.beans.factory.ObjectProvider;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowSubmission;

/** 必审单据可独立于工作流装配，提交和查看流程时才要求提供方存在。 */
public final class OfficeWorkflow {
    private OfficeWorkflow() {
    }

    public static WorkflowSubmission require(ObjectProvider<WorkflowSubmission> provider) {
        WorkflowSubmission workflow = provider.getIfAvailable();
        if (workflow == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "未安装工作流，必审单据可暂存，暂不能提交或查看流程");
        }
        return workflow;
    }

}
