package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;

import org.springframework.util.function.SingletonSupplier;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.workflow.WorkflowBusiness;

/** 预检和运行时共用同一份字段、版本与服务声明。只有真实目录中的参与方能够锁单、回写及执行服务。 */
class BillWorkflowDefinition implements WorkflowBusiness {
    final BillDefinitionForm model;
    final int version;
    private final BillWorkflowFields fields;
    private final SingletonSupplier<Map<String, List<BusinessService>>> directory;

    BillWorkflowDefinition(BillDefinitionForm model, int version, SingletonSupplier<Map<String, List<BusinessService>>> directory) {
        this.directory = directory;
        this.model = model;
        this.version = version;
        this.fields = BillWorkflowFields.from(model);
    }

    @Override
    public String key() {
        return model.objectKey();
    }

    @Override
    public String featureKey() {
        return key().replace('.', '/');
    }

    @Override
    public String name() {
        return model.name();
    }

    @Override
    public String approvalViewKey() {
        return "approval:publishedBill";
    }

    @Override
    public String revision() {
        return Integer.toString(version);
    }

    @Override
    public Map<String, FieldType> conditionFields() {
        return fields.head();
    }

    @Override
    public Map<String, String> conditionLabels() {
        return fields.labels();
    }

    @Override
    public Map<String, Map<String, FieldType>> detailFields() {
        return fields.details();
    }

    @Override
    public Map<String, String> detailLabels() {
        return fields.detailLabels();
    }

    @Override
    public Map<String, FieldHint> fieldHints() {
        return fields.hints();
    }

    @Override
    public List<BusinessService> services() {
        return directory.obtain().getOrDefault(key(), List.of());
    }

    @Override
    public WorkflowBusiness releasedBusiness(String revision) {
        return revision().equals(revision) ? this : null;
    }

    @Override
    public BusinessService releasedService(String code, String revision) {
        return services().stream().filter(item -> item.code().equals(code) && item.revision().equals(revision)).findFirst().orElse(null);
    }

    @Override
    public void lock(Long businessId, Long instanceId) {
        throw new IllegalStateException("预检不能锁定业务单据");
    }

    @Override
    public void completed(Long businessId, Long instanceId, Outcome outcome) {
        throw new IllegalStateException("预检不能回写业务单据");
    }
}
