package sm.domain.sys.development.billdesign.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.function.SingletonSupplier;

import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper.Published;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusinessCatalog;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 以单据正式发布记录为流程业务目录。旧流程按当时的声明解释变量，不读取设计草稿。 */
@Component
@RequiredArgsConstructor
class BillWorkflowCatalog implements WorkflowBusinessCatalog {
    private final BillDesignMapper mapper;
    private final BillDefinitionCodec codec;
    private final CodeBillCatalog codeBills;
    private final BillApprovalStore store;
    private final BillWorkflowDispatcher dispatcher;

    @Override
    public Collection<WorkflowBusiness> businesses() {
        var releases = mapper.publishedWorkflows();
        var versions = releases.stream().collect(Collectors.toUnmodifiableMap(Published::objectKey, Published::publishedVersion));
        // 同一份目录首次列出服务时批量加载。编号查询与历史流程回放不需要当前服务目录。
        var directory = SingletonSupplier.of(() -> dispatcher.services(versions));
        return releases.stream().<WorkflowBusiness>map(release -> {
            var model = codec.read(release.definition());
            check(model.objectKey().equals(release.objectKey()) && model.workflowEnabled(), "流程业务与单据发布记录不一致");
            codeBills.requireAvailable(model.objectKey());
            return new Participant(model, release.publishedVersion(), directory);
        }).toList();
    }

    @Override
    public Collection<WorkflowBusiness> serviceProviders(String businessType) {
        return find(businessType).stream().toList();
    }

    @Override
    public boolean supportsNumberChanges() {
        // 设计单据的编号在创建后固定，提交时冻结的编号始终有效。
        return false;
    }

    @Override
    public Optional<WorkflowBusiness> find(String key) {
        if (!BillChecks.designKey(key)) {
            return Optional.empty();
        }
        var release = mapper.published(key);
        if (release == null) {
            return Optional.empty();
        }
        var model = codec.read(release.definition());
        check(key.equals(model.objectKey()), "单据发布记录与目录不一致");
        if (!model.workflowEnabled()) {
            return Optional.empty();
        }
        codeBills.requireAvailable(key);
        return Optional.of(new Participant(model, release.publishedVersion()));
    }

    private final class Participant implements WorkflowBusiness {
        private final BillDefinitionForm model;
        private final int version;
        private final BillWorkflowFields fields;
        private final SingletonSupplier<Map<String, List<BusinessService>>> directory;

        private Participant(BillDefinitionForm model, int version) {
            this(model, version, SingletonSupplier.of(() -> dispatcher.services(Map.of(model.objectKey(), version))));
        }

        private Participant(BillDefinitionForm model, int version, SingletonSupplier<Map<String, List<BusinessService>>> directory) {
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
        public WorkflowBusiness releasedBusiness(String revision) {
            if (revision().equals(revision)) {
                return this;
            }
            if (revision == null || !revision.matches("[1-9][0-9]{0,9}") || Long.parseLong(revision) >= version) {
                return null;
            }
            int previous = Integer.parseInt(revision);
            var design = mapper.find(key());
            String source = design == null ? null : mapper.release(design.getId(), previous);
            if (source == null) {
                return null;
            }
            var original = codec.read(source);
            return original.workflowEnabled() && key().equals(original.objectKey()) ? new Participant(original, previous) : null;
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
        public void lock(Long businessId, Long instanceId) {
            store.lock(model, businessId, instanceId);
        }

        @Override
        public void completed(Long businessId, Long instanceId, Outcome outcome) {
            store.complete(model, businessId, instanceId, outcome);
        }

        @Override
        public List<BusinessService> services() {
            return directory.obtain().getOrDefault(key(), List.of());
        }

        @Override
        public BusinessService releasedService(String code, String revision) {
            var bound = dispatcher.resolve(key(), version, code, revision);
            return bound == null ? null : bound.service();
        }

        @Override
        public void prepareServiceSubmission(long businessId, BusinessService service) {
            var target = dispatcher.require(key(), version, service).validateSubmission(key(), version, service);
            store.protectTarget(key(), businessId, target);
        }

        @Override
        public Object executeBoundService(ServiceContext context, BusinessService service, Map<String, Object> inputs) {
            return dispatcher.execute(model, version, context, service, inputs);
        }
    }
}
