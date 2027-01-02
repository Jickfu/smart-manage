package sm.system.workflow;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 业务单据声明可用能力，按本领域授权读取引用。写操作参与调用方事务，不得自行开启或提交事务。 */
public interface WorkflowBusiness {
    String key();

    /** 显式关联功能目录；业务 key 不承担领域或应用归属解析职责。 */
    String featureKey();

    String name();

    /** 运行期发布的单据必须返回不可变定义版本，静态提供方使用代码中的字段声明。 */
    default String revision() {
        return null;
    }

    /** 只由引擎按流程发布记录解析原始字段声明。找不到对应版本时禁止切换到新版执行。 */
    default WorkflowBusiness releasedBusiness(String revision) {
        return null;
    }

    /** 审批材料由业务方对应的只读视图展示，视图选择不授予读取权。 */
    default String approvalViewKey() {
        return "approval:" + key();
    }

    /** 按单据的当前完整编号精确查找。编号可跨组织重复，先按原单详情权限和数据范围过滤，再按 ID 升序取最多 limit 条。 */
    default List<Long> findVisibleIdsByNumber(String number, int limit) {
        return List.of();
    }

    /** 批量读取当前可查看单据的最新编号。缺失或无权访问的单据不返回，审批参与资格不能替代原单授权。 */
    default Map<Long, String> visibleNumbers(Collection<Long> ids) {
        return Map.of();
    }

    Map<String, FieldType> conditionFields();

    /** 业务字段的显示名，条件以稳定字段标识保存。 */
    default Map<String, String> conditionLabels() {
        return Map.of();
    }

    /** 可按同行条件判断的明细集合。数字列必须由业务方先统一单位。 */
    default Map<String, Map<String, FieldType>> detailFields() {
        return Map.of();
    }

    /** 明细集合名和“集合.字段”对应的显示名称。 */
    default Map<String, String> detailLabels() {
        return Map.of();
    }

    /** 仅用于条件编辑和展示。明细键为“集合.字段”，不改变表达式类型、比较方式或提交值。 */
    default Map<String, FieldHint> fieldHints() {
        return Map.of();
    }

    enum InputKind {
        ENUM, BOOLEAN, DATE, DATETIME, REFERENCE
    }

    record FieldOption(String value, String label, boolean disabled) {
    }

    record FieldHint(InputKind kind, List<FieldOption> options) {
        public FieldHint {
            options = List.copyOf(options);
        }
    }

    /** 审批前锁定业务主单，并校验仍绑定指定流程轮次。锁顺序固定为主单、实例。 */
    void lock(Long businessId, Long instanceId);

    /** 当前轮次结束时回写业务状态，失败必须使引擎推进一同回滚。 */
    void completed(Long businessId, Long instanceId, Outcome outcome);

    /** 业务服务由所属单据显式注册，只有声明为本单私有的服务限制流程来源。 */
    default List<BusinessService> services() {
        return List.of();
    }

    record Parameter(String key, String name, FieldType type, boolean required) {
    }

    /** 公开范围与写入性质相互独立。输出为空表示服务不返回业务值。 */
    record BusinessService(String code, String name, List<Parameter> inputs, Parameter output, boolean privateToDocument, boolean writes, String revision) {
        public BusinessService {
            inputs = List.copyOf(inputs);
        }

        public BusinessService(String code, String name, List<Parameter> inputs, Parameter output, boolean privateToDocument, boolean writes) {
            this(code, name, inputs, output, privateToDocument, writes, null);
        }

        public BusinessService(String code, String name, List<Parameter> inputs, Parameter output) {
            this(code, name, inputs, output, false, false);
        }

        public String key(String owner) {
            return owner + ":" + code;
        }
    }

    /** 可信身份来自当前实例。流程配置只能决定业务入参，不能替换来源、组织、轮次或触发人。 */
    record ServiceContext(String businessType, Long businessId, Long instanceId, Long orgId, Long triggerId, Long applicantId, Long submitterId) {
        public ServiceContext(String businessType, Long businessId, Long instanceId, Long orgId, Long triggerId) {
            this(businessType, businessId, instanceId, orgId, triggerId, null, null);
        }
    }

    /** 解析流程发布时固定的业务服务。旧版缺失或不匹配时拒绝执行，不允许改绑到当前版本。 */
    default BusinessService releasedService(String code, String revision) {
        return null;
    }

    /** 在新提交的单据事务内复核已绑定写服务，按需登记定义依赖。历史审批、恢复和撤回不会再次调用。 */
    default void prepareServiceSubmission(long businessId, BusinessService service) {
    }

    /** 版本化服务接收已解析的完整声明，避免按编码重新选择最新规则。 */
    default Object executeBoundService(ServiceContext context, BusinessService service, Map<String, Object> inputs) {
        throw new IllegalStateException("该单据没有授权版本化业务服务");
    }

    /** 服务调用和节点推进在同一事务中提交。提供方根据上下文复核业务归属，返回声明的文本或数值。 */
    default Object executeService(ServiceContext context, String serviceCode, Map<String, Object> inputs) {
        throw new IllegalStateException("该单据没有授权业务服务");
    }

    /** 已发布的首版模型未配置参数，在最终交付时按原单据执行并保留原有回执。新发布版本禁止使用此入口。 */
    default String executeReleasedService(Long businessId, Long instanceId, String serviceCode, Long triggerId) {
        throw new IllegalStateException("该单据没有已发布的旧版业务服务");
    }

    enum Outcome {
        APPROVED, REJECTED, WITHDRAWN, TERMINATED
    }

    enum FieldType {
        NUMBER, TEXT
    }
}
