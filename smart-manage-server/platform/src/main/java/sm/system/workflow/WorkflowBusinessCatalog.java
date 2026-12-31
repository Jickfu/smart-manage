package sm.system.workflow;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/** 运行期发布的业务单据目录。查询返回一次调用内的定义快照，不能将当前操作者的权限固化到提供方。 */
public interface WorkflowBusinessCatalog {
    /** 流程设计候选，允许包含未上线的可设计对象；执行引擎必须通过 find 取得运行参与方。 */
    Collection<WorkflowBusiness> businesses();

    default Optional<WorkflowBusiness> findForDesign(String key) {
        return find(key);
    }

    /** 仅用于定位已保存流程所属的功能，允许包含当前不再提供审批的单据，不参与新建或执行。 */
    default Map<String, String> boundFeatureKeys(String featurePrefix) {
        return businesses().stream().filter(item -> item.featureKey().startsWith(featurePrefix))
                .collect(java.util.stream.Collectors.toUnmodifiableMap(WorkflowBusiness::key, WorkflowBusiness::featureKey));
    }

    /** 返回本单据与提供公开服务的其他单据。只有私有服务的目录可按来源键查询，避免打开一个流程时加载所有设计。 */
    default Collection<WorkflowBusiness> serviceProviders(String businessType) {
        return businesses();
    }

    /** 仅当目录内所有单据的提交编号均不可修改时返回 false，工作流据此跳过现编号的反查和回填。 */
    default boolean supportsNumberChanges() {
        return true;
    }

    Optional<WorkflowBusiness> find(String key);
}
