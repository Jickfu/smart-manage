package sm.domain.demo.office.travel.service;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.numberrule.contract.NumberReferenceProvider;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.contract.model.NumberSegmentType;
import sm.domain.sys.base.numberrule.contract.model.NumberVariableDefinition;

@Component
public class TravelNumberReferenceProvider implements NumberReferenceProvider {
    static final String REFERENCE = "demo/office/travel.number";
    @Override
    public NumberReferenceDefinition definition() {
        return new NumberReferenceDefinition(REFERENCE, "demo/office/travel", Set.of(NumberScopeType.GLOBAL, NumberScopeType.ORG),
                List.of(new NumberVariableDefinition("org.number", "组织编码", NumberSegmentType.VARIABLE),
                        new NumberVariableDefinition("bill.bizDate", "业务日期", NumberSegmentType.DATE)));
    }
}
