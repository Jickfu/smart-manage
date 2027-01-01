package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillTemplateForms;
import sm.domain.sys.development.billdesign.model.vo.BillTemplateVO.Preview;
import sm.domain.sys.development.billdesign.model.vo.BillTemplateVO.Review;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

@Service
@Transactional(rollbackFor = Exception.class)
@RequiredArgsConstructor
class BillTemplateTxService {
    private final BillTemplateStore store;
    private final BillDesignWriter writer;
    private final BillDesignMapper designs;
    private final BillDefinitionCodec codec;
    private final SolutionOwnership ownership;
    private final JsonMapper json;

    public void publish(BillTemplateForms.Publish form) {
        check(form.number() != null && form.number().matches(BillChecks.NUMBER_PATTERN), "请填写模板编码，使用小写字母开头的字母、数字和下划线，最多40位");
        check(BillChecks.name(form.name()) && form.description() != null && form.description().length() <= 500 && !form.description().contains("\0"),
                "请填写模板名称（最多100字）并检查说明（最多500字）");
        check(form.coverage() != null && Set.of("DOMAIN", "APPLICATION", "ALL").contains(form.coverage()), "请选择模板可用范围");
        var release = published(form.sourceKey(), form.publishedVersion());
        portable(release);
        store.publish(form, release.id());
    }

    public void status(BillTemplateForms.Status form) {
        check(form.number() != null && form.version() != null && form.enabled() != null, "请选择要启停的模板");
        store.status(form);
    }

    private BillTemplateStore.Release published(String key, Integer revision) {
        BillChecks.parts(key);
        var release = designs.lockCopySource(key);
        current(release != null && revision != null && release.publishedVersion() == revision.intValue());
        return new BillTemplateStore.Release(release.id(), release.definition());
    }

    private BillDefinitionForm portable(BillTemplateStore.Release release) {
        var model = codec.read(release.definition());
        BillChecks.publish(model);
        BillDeliveryDefinition.portable(model);
        return model;
    }

    private static boolean allowed(BillTemplateStore.Template template, String key) {
        String source = template.sourceKey();
        return switch (template.coverage()) {
            case "APPLICATION" -> key.startsWith(source.substring(0, source.lastIndexOf('.') + 1));
            case "DOMAIN" -> key.startsWith(source.substring(0, source.indexOf('.') + 1));
            default -> "ALL".equals(template.coverage());
        };
    }

    private BillTemplateStore.Release resolve(BillTemplateForms.Source source, String target) {
        check(source != null && source.revision() != null && source.revision() > 0 && (source.number() == null) != (source.sourceKey() == null),
                "请指定一个已发布的来源对象或模板版本");
        if (source.number() == null) {
            return published(source.sourceKey(), source.revision());
        }
        var template = store.lock(source.number());
        if (target != null) {
            check(template.enabled() && allowed(template, target), "模板已停用或目标应用不在模板使用范围内");
        }
        return store.release(source.number(), source.revision());
    }

    public Preview preview(BillTemplateForms.Source source) {
        var model = portable(resolve(source, null));
        return new Preview(model, BillDeliveryDefinition.dependencies(model));
    }

    public void copy(BillTemplateForms.Copy form) {
        String key = form.objectKey();
        BillChecks.parts(key);
        check(writer.lock(key) == null, "目标对象编码已存在，请使用新编码");
        var release = resolve(form.source(), key);
        var model = BillDefinitionCopy.remap(portable(release), key, form.name(), form.tables(), Map.of());
        // 复制前复用现有结构、目录、插件和引用预检，不能借草稿占用来源物理表或复制失效契约。
        writer.steps(writer.prepare(null, model, Map.of(), false));
        var saved = writer.save(model, null, form.workspaceGroupId());
        store.record(saved.getId(), release.id(), form.source());
    }

    public Review update(BillTemplateForms.Update form, boolean apply) {
        BillChecks.parts(form.objectKey());
        var design = writer.lock(form.objectKey());
        current(design != null && design.getVersion().equals(form.version()));
        var origin = store.origin(design.getId());
        if (origin == null) {
            check(!apply, "该设计未关联业务模板");
            return new Review(null, 0, null, null, null, null, "该设计未关联业务模板", List.of(), List.of());
        }
        if (origin.number() == null) {
            check(!apply, "独立副本不能应用模板更新");
            return new Review(origin.sourceKey(), origin.publishedVersion(), null, null, null, null, "独立复制，仅保留来源信息", List.of(), List.of());
        }
        var template = store.lock(origin.number());
        String message = null;
        if (!template.enabled() || !allowed(template, design.getObjectKey())) {
            message = "模板已停用或当前应用不在可用范围内，已采用的设计不受影响";
        } else if (origin.pending() != null) {
            message = "模板版本已合入草稿，请先完成单据发布";
        } else if (origin.adopted() == template.revision()) {
            message = "当前已采用最新模板版本";
        }
        if (message != null) {
            check(!apply, message);
            return new Review(origin.sourceKey(), origin.publishedVersion(), origin.number(), origin.adopted(), origin.pending(), null, message, List.of(), List.of());
        }
        var merge = new BillTemplateMerge(json, apply ? form.choices() : null);
        var base = portable(store.release(origin.number(), origin.adopted()));
        var next = portable(store.release(origin.number(), template.revision()));
        var result = merge.compare(base, codec.read(design.getDraft()), next);
        if (apply) {
            current(form.revision() != null && form.revision() == template.revision());
            ownership.requireLocalPublication("BILL", design.getObjectKey());
            var merged = merge.accept(result, form.tables());
            // 冲突逐项选择可能破坏整体布局或依赖，合入草稿前必须再次校验完整定义与物理演进条件。
            writer.steps(writer.prepare(design, merged, Map.of(), false));
            writer.save(merged, design, null);
            store.stage(design.getId(), template.revision());
        }
        return new Review(origin.sourceKey(), origin.publishedVersion(), origin.number(), origin.adopted(), origin.pending(), template.revision(), null, merge.changes(), merge.newTables());
    }
}
