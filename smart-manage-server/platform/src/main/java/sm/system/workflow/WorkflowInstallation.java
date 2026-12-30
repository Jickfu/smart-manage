package sm.system.workflow;

import java.util.List;
import java.util.Set;

/** 工作流领域的应用方案事务参与方。只接受应用方案在持锁复算后生成的目标计划，不接收前端发布正文。 */
public interface WorkflowInstallation {
    /** 上次安装的目标发布版本及本地定义、草稿和发布快照的身份摘要。 */
    record Baseline(int version, String digest) {
    }

    /** 按目标目录推演的流程版本。落地前仍须由真实发布器核对冻结的服务与单据版本。 */
    record Plan(String code, String name, String business, String model, int previousVersion, int version, String publication) {
    }

    /** 提交安装基线和执行历史所需的实际落地信息。 */
    record Installed(String code, int version, String digest, List<String> details) {
    }

    void lock(Set<String> bills, Set<String> codes);

    List<Installed> install(List<Plan> plans, WorkflowReview.Settings settings);
}
