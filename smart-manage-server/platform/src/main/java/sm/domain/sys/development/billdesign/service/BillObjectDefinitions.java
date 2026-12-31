package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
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
        var targets = new HashMap<String, BillDescriptor>();
        var sources = new java.util.TreeMap<String, String>();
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
                        var descriptor = describeReference(model.objectKey(), key);
                        if (lock && "METADATA".equals(descriptor.definitionSource())) {
                            if (sameApplication(model.objectKey(), key)) {
                                var release = mapper.lockDesignRelease(key);
                                BillChecks.current(release != null && descriptor.version() == release.publishedVersion());
                            } else {
                                BillChecks.current(Integer.valueOf(descriptor.version()).equals(mapper.lockPublishedVersion(key)));
                            }
                        }
                        return descriptor;
                    });
                    BillObjectRefChecks.validate(ref, target);
                    MasterDataChecks.reference(model, field, target);
                    var spec = target.masterData();
                    String kind = "CODE".equals(target.definitionSource()) ? "CODE_MASTER_DATA" : "MASTER_DATA";
                    sources.put(ref.objectKey(), spec == null ? target.definitionSource() : kind + ":" + spec.structure() + ":" + spec.scope());
                }
            }
        }
        return sources;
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
