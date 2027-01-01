package sm.domain.sys.development.billdesign.service;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillReleaseCatalog;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper.PropertyConsumer;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper.Version;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 目录浏览和发布校验只读取正式结构，不读取对方设计草稿或业务数据。 */
@Component
@RequiredArgsConstructor
class BillObjectDefinitions implements BillReleaseCatalog {
    private final BillDesignMapper mapper;
    private final BillDefinitionCodec codec;
    private final CodeBillCatalog codeBills;

    @Override
    public Map<String, Integer> currentVersions(Set<String> objectKeys) {
        if (objectKeys.isEmpty()) {
            return Map.of();
        }
        return mapper.publishedVersions(objectKeys).stream().filter(item -> !codeBills.contains(item.objectKey()))
                .collect(Collectors.toUnmodifiableMap(Version::objectKey, Version::publishedVersion));
    }

    @Override
    public Map<String, Integer> designVersions(Set<String> objectKeys) {
        return objectKeys.isEmpty()
                ? Map.of()
                : mapper.designVersions(objectKeys).stream().filter(item -> !codeBills.contains(item.objectKey()))
                        .collect(Collectors.toUnmodifiableMap(Version::objectKey, Version::publishedVersion));
    }

    Map<String, String> checkReferences(BillDefinitionForm model, Map<String, BillDescriptor> candidates) {
        return checkReferences(model, candidates, false);
    }

    Map<String, String> checkReferences(BillDefinitionForm model, Map<String, BillDescriptor> candidates, boolean lock) {
        var sources = new TreeMap<String, String>();
        checkedTargets(model, candidates, lock).forEach((key, target) -> {
            var spec = target.masterData();
            String kind = "CODE".equals(target.definitionSource()) ? "CODE_MASTER_DATA" : "MASTER_DATA";
            sources.put(key, spec == null ? target.definitionSource() : kind + ":" + spec.structure() + ":" + spec.scope());
        });
        return sources;
    }

    /** 同一引用目标只读取一次。发布从描述中提取来源，投用检查直接复用核验过的描述。 */
    Map<String, BillDescriptor> checkedTargets(BillDefinitionForm model, Map<String, BillDescriptor> candidates, boolean lock) {
        var targets = new TreeMap<String, BillDescriptor>();
        for (var section : model.entities()) {
            for (var field : section.fields()) {
                var ref = field.objectRef();
                if (ref != null) {
                    check(!model.objectKey().equals(ref.objectKey()), "单据不能引用自身");
                    var target = targets.computeIfAbsent(ref.objectKey(), key -> {
                        // 方案已按顺序锁定候选。单独发布时锁住引用的资料，避免同时撤销公开属性。
                        if (candidates.containsKey(key)) {
                            return candidates.get(key);
                        }
                        return describeReference(model.objectKey(), key, lock);
                    });
                    BillObjectRefChecks.validate(ref, target);
                    MasterDataChecks.reference(model, field, target);
                }
            }
        }
        return targets;
    }

    /** 只为回填试算重绑本批次待升级的设计对象。旧版必须仍能提供所选投影，代码对象始终按精确版本处理。 */
    BillDefinitionForm forBackfill(BillDefinitionForm model, Map<String, String> sources) {
        var versions = designVersions(sources.keySet());
        var targets = new TreeMap<String, BillDescriptor>();
        for (var section : model.entities()) {
            for (var field : section.fields()) {
                var ref = field.objectRef();
                if (ref == null || versions.getOrDefault(ref.objectKey(), ref.version()) >= ref.version()) {
                    continue;
                }
                var target = targets.computeIfAbsent(ref.objectKey(), key -> describeReference(model.objectKey(), key));
                check(target.version() + 1 == ref.version(), "引用版本已变化，请重新预检：" + ref.objectKey());
            }
        }
        if (targets.isEmpty()) {
            return model;
        }
        var bound = BillDeliveryDefinition.bind(model, targets);
        try {
            checkReferences(bound, targets);
        } catch (BizException incompatible) {
            throw new BizException(ResultEnum.PARAM_ERROR, "回填需要的引用属性在当前版本不可用，请先升级引用对象并重新预检", incompatible);
        }
        return bound;
    }

    void checkDisclosure(BillDefinitionForm installed, BillDefinitionForm next) {
        if (!installed.hasMasterData() || !next.hasMasterData()) {
            return;
        }
        var removed = installed.masterData().lookupFields().stream().filter(id -> !next.masterData().lookupFields().contains(id)).toList();
        if (removed.isEmpty()) {
            return;
        }
        // 多个公开属性一起撤下时，只扫描一次全部发布快照。
        var properties = removed.stream().map(id -> "field:" + id).toList();
        var consumers = mapper.propertyConsumers(installed.objectKey(), properties).stream().collect(Collectors.groupingBy(
                PropertyConsumer::property, Collectors.mapping(PropertyConsumer::objectKey, Collectors.joining("、"))));
        for (String id : removed) {
            String objects = consumers.get("field:" + id);
            if (objects != null) {
                var field = BillFieldChecks.find(installed.entities().getFirst(), id);
                throw new BizException(ResultEnum.PARAM_ERROR, "公开属性“" + field.name() + "”仍被引用，请先调整：" + objects);
            }
        }
    }

    static boolean sameApplication(String owner, String key) {
        return key.startsWith(owner.substring(0, owner.lastIndexOf('.') + 1));
    }

    /** 开发中的应用可以先发布自己的资料再设计消费单据。跨应用只能引用已上线的资源。 */
    BillDescriptor describeReference(String owner, String key) {
        return describe(key, sameApplication(owner, key));
    }

    /** 单独发布和应用上线都要在事务结束前保护已核实的目标版本；普通预检只读取快照。 */
    BillDescriptor describeReference(String owner, String key, boolean lock) {
        var descriptor = describeReference(owner, key);
        if (lock && "METADATA".equals(descriptor.definitionSource())) {
            if (sameApplication(owner, key)) {
                var release = mapper.lockDesignRelease(key);
                BillChecks.current(release != null && descriptor.version() == release.publishedVersion());
            } else {
                BillChecks.current(Integer.valueOf(descriptor.version()).equals(mapper.lockPublishedVersion(key)));
            }
        }
        return descriptor;
    }

    BillDescriptor describe(String key) {
        return describe(key, true);
    }

    private BillDescriptor describe(String key, boolean designing) {
        check(key != null && !key.isBlank(), "请选择业务单据");
        var code = codeBills.find(key);
        if (code.isPresent()) {
            if (!mapper.codeAvailable(key)) {
                throw new BizException(ResultEnum.NOT_FOUND, "代码对象所在应用不可用或与已发布对象冲突：" + key);
            }
            return code.get();
        }
        var release = designing ? mapper.designRelease(key) : mapper.published(key);
        if (release == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "未找到已发布的业务对象定义：" + key);
        }
        var model = codec.read(release.definition());
        check(key.equals(model.objectKey()), "单据发布记录与目录不一致");
        return BillDescriptors.published(model, release.publishedVersion());
    }
}
