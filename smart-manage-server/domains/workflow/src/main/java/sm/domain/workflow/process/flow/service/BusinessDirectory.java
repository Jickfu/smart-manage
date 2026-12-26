package sm.domain.workflow.process.flow.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import sm.system.workflow.WorkflowBusiness;

/** 显式业务声明，重复标识在装配时拒绝。 */
@Component
class BusinessDirectory {
    private final Map<String, WorkflowBusiness> entries;
    BusinessDirectory(List<WorkflowBusiness> providers) {
        entries = providers.stream().collect(Collectors.toUnmodifiableMap(WorkflowBusiness::key, Function.identity()));
    }

    WorkflowBusiness require(String key) {
        if (key == null || !entries.containsKey(key)) {
            throw FlowRules.invalid("未安装相应的业务单据");
        }
        return entries.get(key);
    }

    Collection<WorkflowBusiness> providers() {
        return entries.values();
    }
}
