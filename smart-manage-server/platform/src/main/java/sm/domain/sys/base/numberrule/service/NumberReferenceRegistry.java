package sm.domain.sys.base.numberrule.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.numberrule.contract.NumberPublication.Kind;
import sm.domain.sys.base.numberrule.contract.NumberReferenceProvider;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.contract.model.NumberSegmentType;
import sm.domain.sys.base.numberrule.contract.model.NumberVariableDefinition;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Component
public class NumberReferenceRegistry {
    private final Map<String, NumberReferenceDefinition> definitions;

    private final NumberReferenceMapper references;

    public NumberReferenceRegistry(NumberReferenceMapper references, List<NumberReferenceProvider> providers) {
        this.references = references;
        Map<String, NumberReferenceDefinition> registered = new LinkedHashMap<>();
        for (NumberReferenceProvider provider : providers) {
            NumberReferenceDefinition definition = provider.definition();
            if (registered.putIfAbsent(definition.referenceKey(), definition) != null) {
                throw new IllegalStateException("编号引用重复注册：" + definition.referenceKey());
            }
        }
        this.definitions = Map.copyOf(registered);
    }

    boolean registeredByCode(String referenceKey) {
        return definitions.containsKey(referenceKey);
    }

    public NumberReferenceDefinition require(String referenceKey) {
        NumberReferenceDefinition definition = definitions.get(referenceKey);
        if (definition != null) {
            return definition;
        }
        // 不把发布对象写进启动期 Map。其他实例提交后，本实例的下一事务直接读取最新登记。
        var design = references.selectDesign(referenceKey);
        if (design == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编号引用未在业务模块注册：" + referenceKey);
        }
        return require(referenceKey, design.featureKey(), design.designKind());
    }

    NumberReferenceDefinition require(String referenceKey, String featureKey, String designKind) {
        if (designKind == null) {
            return require(referenceKey);
        }
        if (registeredByCode(referenceKey) || !referenceKey.equals(featureKey + ".number")) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "编号引用与已发布对象冲突：" + referenceKey);
        }
        return design(referenceKey, featureKey, Kind.valueOf(designKind));
    }

    static NumberReferenceDefinition design(String referenceKey, String featureKey, Kind kind) {
        var organization = new NumberVariableDefinition("org.number", "组织编码", NumberSegmentType.VARIABLE);
        var date = new NumberVariableDefinition("bill.bizDate", "业务日期", NumberSegmentType.DATE);
        return new NumberReferenceDefinition(referenceKey, featureKey,
                kind == Kind.MASTER_GLOBAL ? Set.of(NumberScopeType.GLOBAL) : Set.of(NumberScopeType.GLOBAL, NumberScopeType.ORG),
                kind == Kind.BILL ? List.of(organization, date) : List.of(organization));
    }
}
