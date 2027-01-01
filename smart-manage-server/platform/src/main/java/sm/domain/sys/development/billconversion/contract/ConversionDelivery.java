package sm.domain.sys.development.billconversion.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.system.workflow.WorkflowBusiness.BusinessService;

/** 方案交付仅携带规则正文，发布时的公开结构由本地业务对象重新提供。归属校验、事务与日志由方案模块负责。 */
public interface ConversionDelivery {
    /** version 为规则发布版，changed 表示本地存在未发布的修改。codeKey 只标记混合规则在包外的代码单据。 */
    record Item(String number, String name, String sourceKey, String targetKey, int sourceVersion, int targetVersion, int version, boolean changed, String codeKey) {
    }

    record Resource(Item item, String definition, Map<String, String> externalCodes) {
        public Resource {
            externalCodes = Map.copyOf(externalCodes);
        }

        public Resource(Item item, String definition) {
            this(item, definition, Map.of());
        }
    }

    /** previous 是本地发布的规则正文，首次安装时为 null。definition 为安装后的本地正文，未变更时保留原文。 */
    record Plan(String number, int previousVersion, int version, boolean changed, String definition, String previous, List<String> dependencies) {
        public Plan {
            dependencies = List.copyOf(dependencies);
        }
    }

    /** 使用候选单据与规则发布版构造流程服务签名，不依赖目标环境已经安装该规则。 */
    BusinessService workflowService(Item item, int version, String sourceName, String targetName);

    List<Item> published();

    /** 未占用返回 null，只有草稿时发布版为零且无可交付的正文。 */
    Resource find(String number);

    /** 由模块解析本地设计，调用者不得传入客户端规则正文。 */
    Resource draft(String number);

    Resource remap(Resource source, String number, Map<String, String> references);

    Plan planDraft(Resource source, Map<String, BillDescriptor> candidates);

    void publishDraft(Resource source, Plan plan);

    /** 仅校验候选版本和规则，不保存草稿、不执行插件。 */
    Plan plan(Resource source, Map<String, BillDescriptor> candidates);

    /** 变更单据版本时必须同步重编译受影响的其他已发布规则。 */
    List<String> affected(Set<String> changedKeys);

    /** 在上层安装事务锁定单据前取得全部规则锁，直至本次安装完成。 */
    void lock(Set<String> numbers);

    /** 两端单据发布后，按实际版本复核并写入目标规则。 */
    void install(Resource source, Plan plan);
}
