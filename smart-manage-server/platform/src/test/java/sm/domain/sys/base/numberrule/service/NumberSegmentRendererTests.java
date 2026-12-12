package sm.domain.sys.base.numberrule.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.contract.model.NumberSegmentType;
import sm.domain.sys.base.numberrule.contract.model.NumberVariableDefinition;
import sm.domain.sys.base.numberrule.model.NumberResetPeriod;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NumberSegmentRendererTests {
    private final NumberReferenceDefinition reference = new NumberReferenceDefinition(
            "purchase", "feature", Set.of(NumberScopeType.ORG),
            List.of(
                    new NumberVariableDefinition("org.number", "组织编码", NumberSegmentType.VARIABLE),
                    new NumberVariableDefinition("bill.bizDate", "业务日期", NumberSegmentType.DATE)));

    @Test
    void rendersControlledSegments() {
        List<NumberRuleSegmentEntity> segments = List.of(
                segment(1, "VARIABLE", "org.number", null, null, "-"),
                segment(2, "FIXED", "PR", null, null, "-"),
                segment(3, "DATE", "bill.bizDate", "yyyyMMdd", null, "-"),
                segment(4, "SEQUENCE", null, null, 5, ""));
        NumberSegmentRenderer.validate(segments, reference, NumberResetPeriod.NEVER);
        NumberVariableResolverRegistry resolvers = new NumberVariableResolverRegistry(List.of(
                new NumberVariableResolver() {
                    public String variableKey() {
                        return "org.number";
                    }

                    public String resolve(NumberGenerationContext context) {
                        return "SM";
                    }
                }));

        assertEquals("SM-PR-20260815-00012", NumberSegmentRenderer.render(segments, 12,
                NumberGenerationContext.forOrganization(1L, LocalDate.of(2026, 8, 15)), resolvers));
    }

    @Test
    void rejectsUnknownVariablesAndMultipleSequences() {
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(
                segment(1, "VARIABLE", "entity.field", null, null, "-"),
                segment(2, "SEQUENCE", null, null, 5, "")), reference, NumberResetPeriod.NEVER));
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(
                segment(1, "SEQUENCE", null, null, 4, "-"),
                segment(2, "SEQUENCE", null, null, 5, "")), reference, NumberResetPeriod.NEVER));
    }

    @Test
    void rendersBuiltInSystemDateWithoutBusinessDate() {
        List<NumberRuleSegmentEntity> segments = List.of(
                segment(1, "DATE", NumberRuleBuiltInVariables.SYSTEM_DATE_KEY, "yyyyMMdd", null, "-"),
                segment(2, "SEQUENCE", null, null, 3, ""));

        NumberSegmentRenderer.validate(segments, reference, NumberResetPeriod.NEVER);

        assertEquals(LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "-001",
                NumberSegmentRenderer.render(segments, 1,
                        new NumberGenerationContext(null, null, null),
                        new NumberVariableResolverRegistry(List.of())));
    }

    @Test
    void periodicCategoryRuleRequiresSystemDateSegment() {
        var category = new NumberReferenceDefinition("category", "feature", Set.of(NumberScopeType.CATEGORY), List.of());
        var sequence = segment(1, "SEQUENCE", null, null, 4, "");
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(sequence), category, NumberResetPeriod.DAY));
        NumberSegmentRenderer.validate(List.of(sequence), category, NumberResetPeriod.NEVER);
        NumberSegmentRenderer.validate(List.of(
                segment(1, "DATE", NumberRuleBuiltInVariables.SYSTEM_DATE_KEY, "yyyyMMdd", null, "-"),
                segment(2, "SEQUENCE", null, null, 4, "")), category, NumberResetPeriod.DAY);
    }

    private NumberRuleSegmentEntity segment(int sort, String type, String value, String format,
            Integer length, String separator) {
        NumberRuleSegmentEntity segment = new NumberRuleSegmentEntity();
        segment.setSort(sort);
        segment.setSegmentType(type);
        segment.setValue(value);
        segment.setFormat(format);
        segment.setLength(length);
        segment.setSeparator(separator);
        return segment;
    }
}
