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

    Map<String, String> checkReferences(BillDefinitionForm model, Map<String, BillDescriptor> candidates) {
        var targets = new HashMap<String, BillDescriptor>();
        var sources = new java.util.TreeMap<String, String>();
        for (var section : model.entities()) {
            for (var field : section.fields()) {
                var ref = field.objectRef();
                if (ref != null) {
                    check(!model.objectKey().equals(ref.objectKey()), "单据不能引用自身");
                    var target = targets.computeIfAbsent(ref.objectKey(), key -> candidates.containsKey(key) ? candidates.get(key) : describe(key));
                    BillObjectRefChecks.validate(ref, target);
                    sources.put(ref.objectKey(), target.definitionSource());
                }
            }
        }
        return sources;
    }

    BillDescriptor describe(String key) {
        check(key != null && !key.isBlank(), "请选择业务单据");
        var code = codeBills.find(key);
        if (code.isPresent()) {
            if (!mapper.codeAvailable(key)) {
                throw new BizException(ResultEnum.NOT_FOUND, "代码单据所在应用不可用或与已发布对象冲突");
            }
            return code.get();
        }
        var release = mapper.published(key);
        if (release == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "未找到已发布的单据定义");
        }
        var model = codec.read(release.definition());
        check(key.equals(model.objectKey()), "单据发布记录与目录不一致");
        return BillDescriptors.published(model, release.publishedVersion());
    }
}
