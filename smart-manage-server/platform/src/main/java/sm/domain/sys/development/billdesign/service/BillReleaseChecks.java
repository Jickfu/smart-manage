package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper.RegisteredRelease;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.formula.contract.FormulaCatalog;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 投用检查只读正式配置，实际上线在同一套校验中锁定应用与引用目标。 */
@Component
@RequiredArgsConstructor
class BillReleaseChecks {
    private final BillDefinitionCodec codec;
    private final CodeBillCatalog codeBills;
    private final BillCatalogWriter catalog;
    private final BillReferences references;
    private final BillObjectDefinitions definitions;
    private final BillPlugins plugins;
    private final FormulaCatalog functions;
    private final BillResourceProvider resources;
    private final BillNumbers numbers;
    private final ObjectProvider<AttachmentGateway> files;

    record Checked(BillDefinitionForm model, List<BillDescriptor> targets, boolean numberReady, boolean attachmentReady) {
    }

    Checked inspect(RegisteredRelease release, boolean lock) {
        return inspect(release, published(release), lock);
    }

    Optional<Checked> inspectDataset(RegisteredRelease release) {
        var model = published(release);
        return model.hasMasterData() ? Optional.of(inspect(release, model, false)) : Optional.empty();
    }

    private BillDefinitionForm published(RegisteredRelease release) {
        String key = release.key();
        check(release.definition() != null, "缺少已发布版本：" + key);
        var model = codec.read(release.definition());
        check(key.equals(model.objectKey()), "发布记录与对象键不一致：" + key);
        return model;
    }

    private Checked inspect(RegisteredRelease release, BillDefinitionForm model, boolean lock) {
        String key = release.key();
        check(release.featureId() != null, "缺少已发布对象的功能登记：" + key);
        codeBills.requireAvailable(key);
        BillChecks.publish(model);
        catalog.checkInstalled(model, catalog.application(key, lock), release.featureId());
        references.checkCategories(model, lock);
        var targets = definitions.checkedTargets(model, Map.of(), lock);
        plugins.validate(model);
        new BillRulePlan(model, functions);
        resources.validate(model);
        boolean attachmentReady = true;
        if (model.dataPolicy() != null || model.attachments() != null) {
            var resource = resources.find(key);
            if (model.dataPolicy() != null) {
                check(resource.isPresent() && resource.get().dataScopeActions().containsAll(BillDataPolicy.scopeActions(model.dataPolicy().actions())), "数据范围操作登记不完整：" + key);
            }
            if (model.attachments() != null) {
                attachmentReady = resource.isPresent() && resource.get().supportsAttachments() && files.getIfAvailable() != null;
            }
        }
        return new Checked(model, List.copyOf(targets.values()), numbers.ready(model), attachmentReady);
    }
}
