package sm.domain.sys.base.basicdata.service;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.numberrule.contract.NumberReferenceProvider;
import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.contract.model.NumberSegmentType;
import sm.domain.sys.base.numberrule.contract.model.NumberVariableDefinition;

@Component
public class BasicDataNumberReferenceProvider implements NumberReferenceProvider {
    @Override
    public NumberReferenceDefinition definition() {
        return new NumberReferenceDefinition(
                NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE,
                "sys/base/basic-data",
                Set.of(NumberScopeType.GLOBAL, NumberScopeType.CATEGORY),
                List.of(new NumberVariableDefinition(
                        "category.number", "基础资料分类编码", NumberSegmentType.VARIABLE)));
    }
}
