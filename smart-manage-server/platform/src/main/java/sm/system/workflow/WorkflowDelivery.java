package sm.system.workflow;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 应用方案对可选工作流的只读入口。导出和预检均不发布流程、不执行节点、不授予权限。 */
public interface WorkflowDelivery {
    /** 已发布的单个版本。规则编码只用于选择成员，发布时还须核对冻结的来源版本。 */
    record Option(String code, String name, int version, String business, List<String> rules) {
    }

    /** 单据和服务按本地候选版本编译。来源版本独立核对，引用字段按单头键或明细集合.字段键列出。 */
    record Candidate(WorkflowBusiness business, int sourceVersion, Map<String, Integer> ruleVersions, Set<String> referenceFields) {
    }

    record Preview(String business, int previousVersion, List<String> details, List<String> issues) {
    }

    List<Option> catalog(Set<String> billKeys);

    String export(String code, int version, Candidate source);

    /** 同一已安装制品只核对目标基线及服务契约，不能重新按来源编码推测参与人。 */
    Preview preview(WorkflowReview.Source source, Map<String, Candidate> candidates, boolean sameRelease);

    /** 列出单据换版及其受影响的转换规则会牵涉的本地启用方案，包含应用方案以外的流程。 */
    List<String> impacts(Set<String> changedBills, Set<String> affectedRules);
}
