package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import sm.system.workflow.WorkflowBusiness;

/** 应用方案只管理定义。调用方负责管理员授权、成员归属、安装基线和整包事务，发布器拥有结构、目录和版本规则。 */
public interface BillDelivery {
    record Summary(String objectKey, String name, int version, boolean changed, String objectKind, List<String> references, boolean workflowEnabled) {
    }

    /** definition 是现行已发布的单据定义正文，外层格式号由方案清单维护。 */
    record Snapshot(String objectKey, String name, int version, String definition, Map<String, String> referenceSources, boolean workflowEnabled, int schemaVersion) {
    }

    /**
     * previous 在首次安装时为空。物理名称含关系表与查询索引，以便在执行前检查整包重名。
     * pendingNumberBinding 表示发布后仍需本地配置，无法与审批切换一起投用。
     */
    record Plan(BillDescriptor descriptor, String definition, String previous, int previousVersion,
            List<String> changes, List<String> tables, List<String> dependencies, Map<String, String> referenceSources,
            List<String> publicationIssues, boolean pendingNumberBinding, BillEvolution evolution) {
        public Plan(BillDescriptor descriptor, String definition, String previous, int previousVersion,
                List<String> changes, List<String> tables, List<String> dependencies, Map<String, String> referenceSources,
                List<String> publicationIssues, boolean pendingNumberBinding) {
            this(descriptor, definition, previous, previousVersion, changes, tables, dependencies, referenceSources, publicationIssues, pendingNumberBinding, null);
        }
    }

    /** 仅供生成跨环境基线摘要，历史正文不进入交付包。 */
    record Revision(int version, String definition, List<BillEvolution.Fill> fills) {
    }

    /** 流程变量投影会丢失引用类型，额外保留可定位固定值的原始字段键。 */
    record Approval(WorkflowBusiness business, Set<String> referenceFields) {
    }

    Approval approval(String definition, int version, List<WorkflowBusiness.BusinessService> services);

    List<Summary> list();

    /** 仅从目标库读取本地草稿，由协同发布持锁后再次核对，不接受浏览器提供定义。 */
    Plan planDraft(String key, Map<String, BillDescriptor> candidates);

    void publishDraft(Plan plan);

    Snapshot export(String objectKey);

    /** 在组包事务内按对象键、版本号逐条读取，消费方仅保留摘要和迁移声明。 */
    void visitHistory(Set<String> objectKeys, BiConsumer<String, Revision> visitor);

    Plan plan(String objectKey, String definition, Map<String, BillDescriptor> candidates, String creatingApplication, List<BillEvolution.Fill> fills);

    Set<String> references(String definition);

    /** 复制时仅调整声明的资源身份、物理表和跨对象引用，引用版本由候选发布计划重新绑定。 */
    String remap(String definition, String objectKey, String name, Map<String, String> tablesBySectionId, Map<String, String> referencesByKey);

    /** 不保存草稿。调用方按依赖先后顺序传入已规划的单据，其他引用必须由目标目录提供。 */
    Plan plan(String objectKey, String definition, Map<String, BillDescriptor> candidates);

    /** 目标应用尚待创建时只读取目录，仍须校验实际领域和全局标识冲突。 */
    Plan plan(String objectKey, String definition, Map<String, BillDescriptor> candidates, String creatingApplication);

    /** 在外层事务内按相同顺序锁住整组对象，再重新计算并确认计划。 */
    void lock(Set<String> objectKeys);

    /** 仅接受安装事务内重新计算的计划。已确认的预检数据不具有修改设计的权限。 */
    void install(Plan plan);
}
