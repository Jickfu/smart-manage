package sm.system.workflow;

import java.util.Map;

/** 应用首次上线和恢复时核实必审单据的已启用方案。调用方在目录变更事务中持有应用锁。 */
public interface WorkflowReadiness {
    void verify(Map<String, Integer> businessVersions);
}
