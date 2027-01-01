package sm.system.workflow;

import java.util.List;
import java.util.Map;

/** 同库复制和协同发布仅生成独立定义，从不携带审批范围或签发自动执行授权。 */
public interface WorkflowDevelopment {
    record Plan(String source, String sourceId, String code, String name, String business, String model, String publication,
            int previousVersion, int version, String evidence, List<String> details) {
    }
    Plan prepare(WorkflowDelivery.Option source, String targetCode, WorkflowDelivery.Candidate candidate, Map<String, String> rules);

    String publish(Plan plan);
}
