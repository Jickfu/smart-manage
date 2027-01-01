package sm.system.workflow;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** 应用上线与投用检查共用的审批方案核对契约，不创建流程实例。 */
public interface WorkflowReadiness {
    /** 由业务提供方解析冻结服务的目标键。解析失败只影响绑定该服务的审批方案。 */
    @FunctionalInterface
    interface TargetCheck {
        String resolve(WorkflowBusiness.BusinessService service);
    }

    /** 仅传递已核验的自动写入节点标识，不传递脚本、输入值或流程变量。 */
    record Automatic(String route, String node, String service, String code, String revision, String target) {
    }

    /** 只读快照。写入路径在已加载的流程图上判断，不暴露审批模型、重新查询或执行服务。 */
    record Coverage(int candidates, boolean conditional, List<Automatic> automatic, List<String> warnings, Predicate<Set<String>> writePath) {
        public List<String> targets() {
            return automatic.stream().map(Automatic::target).distinct().sorted().toList();
        }
    }

    /** 上线时锁住业务和关联资源，全部启用方案均须有效。 */
    Coverage lockAndInspect(String business, int version, TargetCheck checkTarget);

    /** 无具体业务输入时，不代入金额等条件，也不执行自动节点。 */
    Coverage inspect(String business, int version, Long orgId, TargetCheck checkTarget);
}
