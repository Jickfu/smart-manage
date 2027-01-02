package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.function.SingletonSupplier;

import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.common.DraftConflict;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowBusiness.BusinessService;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 应用方案的单据参与方，不自行开启事务，也不读取或分配目标环境的角色授权。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillDeliveryService implements BillDelivery {
    private final BillDesignMapper mapper;
    private final BillDefinitionCodec codec;
    private final BillObjectDefinitions definitions;
    private final BillDesignWriter writer;
    private final BillCatalogWriter catalog;
    private final BillEvolutionStore store;

    @Override
    public void visitHistory(Set<String> objectKeys, BiConsumer<String, Revision> visitor) {
        store.visitHistory(objectKeys, visitor);
    }

    @Override
    public Approval approval(String definition, int version, List<BusinessService> services) {
        var model = BillDeliveryDefinition.candidate(definition);
        check(model.workflowEnabled(), "单据未开启审批：" + model.objectKey());
        var references = new HashSet<String>();
        for (var section : model.entities()) {
            String prefix = section == model.entities().getFirst() ? "" : section.key() + ".";
            for (var field : section.fields()) {
                if (BillReferenceSource.target(field) != null) {
                    references.add(prefix + field.key());
                }
            }
        }
        var directory = SingletonSupplier.of(Map.of(model.objectKey(), List.copyOf(services)));
        return new Approval(new BillWorkflowDefinition(model, version, directory), Set.copyOf(references));
    }

    @Override
    public List<Summary> list() {
        return mapper.deliveryOptions().stream().map(option -> new Summary(option.objectKey(), option.name(), option.version(),
                option.changed(), option.objectKind(), option.referenceKeys() == null ? List.of() : List.of(option.referenceKeys().split(",")), option.workflowEnabled())).toList();
    }

    @Override
    public Plan planDraft(String key, Map<String, BillDescriptor> candidates) {
        var publication = prepareDraft(key, candidates, false);
        return describe(publication, writer.evolution(publication, null, List.of(), false).summary());
    }

    @Override
    public void publishDraft(Plan plan) {
        var publication = prepareDraft(plan.descriptor().objectKey(), Map.of(), true);
        var evolution = writer.evolution(publication, null, List.of(), true);
        check(plan.equals(describe(publication, evolution.summary())), "单据草稿、依赖或存量数据已变化，请重新预检");
        writer.publish(publication, evolution);
    }

    private BillDesignWriter.Publication prepareDraft(String key, Map<String, BillDescriptor> candidates, boolean lock) {
        var entity = lock ? writer.lock(key) : mapper.find(key);
        check(entity != null, "单据草稿不存在：" + key);
        var draft = codec.read(entity.getDraft());
        BillChecks.publish(draft);
        var targets = new HashMap<String, BillDescriptor>();
        for (String reference : BillDeliveryDefinition.references(draft)) {
            var target = candidates.get(reference);
            targets.put(reference, target == null ? definitions.describeReference(key, reference) : target);
        }
        // 本地协同发布允许保留本环境的固定资料值，仅重绑经过用户确认的定义引用。
        var bound = BillDeliveryDefinition.bind(draft, targets);
        return writer.prepare(entity, bound, lock ? Map.of() : targets, lock);
    }

    @Override
    public Snapshot export(String objectKey) {
        var release = mapper.designRelease(objectKey);
        check(release != null, "该业务对象尚未发布或所属应用不可用：" + objectKey);
        var model = codec.read(release.definition());
        check(objectKey.equals(model.objectKey()), "发布记录与对象键不匹配");
        BillChecks.publish(model);
        BillDeliveryDefinition.portable(model);
        var sources = definitions.checkReferences(model, Map.of());
        return new Snapshot(objectKey, model.name(), release.publishedVersion(), BillDeliveryDefinition.write(model), sources, model.workflowEnabled(), BillDefinitionCodec.version(model));
    }

    @Override
    public Set<String> references(String definition) {
        return BillDeliveryDefinition.references(BillDeliveryDefinition.read(definition));
    }

    @Override
    public String remap(String definition, String objectKey, String name, Map<String, String> tablesBySectionId, Map<String, String> referencesByKey) {
        var source = BillDeliveryDefinition.read(definition);
        return BillDeliveryDefinition.write(BillDefinitionCopy.remap(source, objectKey, name, tablesBySectionId, referencesByKey));
    }

    @Override
    public Plan plan(String objectKey, String definition, Map<String, BillDescriptor> candidates) {
        return plan(objectKey, definition, candidates, null);
    }

    @Override
    public Plan plan(String objectKey, String definition, Map<String, BillDescriptor> candidates, String creatingApplication) {
        return plan(objectKey, definition, candidates, creatingApplication, List.of());
    }

    @Override
    public Plan plan(String objectKey, String definition, Map<String, BillDescriptor> candidates, String creatingApplication, List<BillEvolution.Fill> fills) {
        var publication = prepare(objectKey, definition, candidates, false, creatingApplication);
        return describe(publication, writer.evolution(publication, fills, List.of(), false).summary());
    }

    @Override
    public void lock(Set<String> objectKeys) {
        for (String key : objectKeys.stream().sorted().toList()) {
            writer.lockDelivery(key);
        }
    }

    @Override
    public void install(Plan plan) {
        String key = plan.descriptor().objectKey();
        BillChecks.requireContext(key);
        // 依赖已按拓扑顺序发布。此时必须对实际目录重新绑定，不能信任包内或预览时的候选对象。
        var publication = prepare(key, plan.definition(), Map.of(), true, null);
        var evolution = writer.evolution(publication, plan.evolution().fills(), List.of(), true);
        check(plan.equals(describe(publication, evolution.summary())), "对象定义、依赖或安装计划有变化，请重新预检：" + key);
        writer.publish(publication, evolution);
    }

    private BillDesignWriter.Publication prepare(String key, String definition, Map<String, BillDescriptor> candidates, boolean installing, String creatingApplication) {
        var model = BillDeliveryDefinition.read(definition);
        check(model.objectKey().equals(key), "方案成员与业务对象键不一致：" + key);
        var entity = installing ? writer.lock(key) : mapper.find(key);
        DraftConflict.require(entity == null || entity.getPublishedVersion() > 0, 0, "已存在同名未发布草稿：" + key);

        var targets = new HashMap<String, BillDescriptor>();
        for (String reference : BillDeliveryDefinition.references(model)) {
            var target = candidates.get(reference);
            targets.put(reference, target == null ? definitions.describeReference(key, reference) : target);
        }
        BillDefinitionForm bound = BillDeliveryDefinition.bind(model, targets);
        check(codec.write(bound).length() <= 1_000_000, "对象设计内容过大：" + key);
        // 真实安装按当前发布版本重新取得外部引用锁，不能把刚才读取的目标当作已锁定的候选。
        var publication = writer.prepare(entity, bound, installing ? Map.of() : targets, installing, creatingApplication);
        if (entity != null) {
            DraftConflict.require(store.draft(entity.getId()).isEmpty(), entity.getPublishedVersion(), "对象有本地未发布的回填方案：" + key);
            DraftConflict.require(publication.installed().equals(codec.read(entity.getDraft())), entity.getPublishedVersion(), "对象有本地未发布修改，请先处理草稿：" + key);
            catalog.checkFeature(publication.installed(), publication.appId(), entity.getFeatureId());
        }
        return publication;
    }

    private Plan describe(BillDesignWriter.Publication publication, BillEvolution evolution) {
        var model = publication.next();
        String previous = publication.installed() == null ? null : BillDeliveryDefinition.write(publication.installed());
        return new Plan(BillDescriptors.published(model, publication.nextVersion()), BillDeliveryDefinition.write(model), previous, publication.previousVersion(), evolution.changes(),
                BillTableSchema.physicalNames(model), BillDeliveryDefinition.dependencies(model), publication.referenceSources(),
                evolution.issues(), publication.pendingNumberBinding(), evolution);
    }
}
