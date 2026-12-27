package sm.domain.sys.base.numberrule.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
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

@Isolated("编号测试会临时切换 JVM 的格式化区域")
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
        NumberSegmentRenderer.validate(segments, reference, NumberResetPeriod.NEVER, 1);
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
                NumberGenerationContext.forOrganization(1L, LocalDate.of(2026, 8, 15)), resolvers, LocalDate.of(2026, 8, 16)));
    }

    @Test
    void dateAndSequenceKeepAsciiDigitsAcrossServerLocales() {
        var segments = List.of(segment(1, "DATE", "bill.bizDate", "yyyyMMdd", null, "-"),
                segment(2, "SEQUENCE", null, null, 4, ""));
        var date = LocalDate.of(2026, 8, 15);
        var original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
            assertEquals("20260815-0042", NumberSegmentRenderer.render(segments, 42,
                    NumberGenerationContext.forOrganization(1L, date), new NumberVariableResolverRegistry(List.of()), date));
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }

    @Test
    void rejectsUnknownVariablesAndMultipleSequences() {
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(
                segment(1, "VARIABLE", "entity.field", null, null, "-"),
                segment(2, "SEQUENCE", null, null, 5, "")), reference, NumberResetPeriod.NEVER, 1));
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(
                segment(1, "SEQUENCE", null, null, 4, "-"),
                segment(2, "SEQUENCE", null, null, 5, "")), reference, NumberResetPeriod.NEVER, 1));
    }

    @Test
    void rendersBuiltInSystemDateWithoutBusinessDate() {
        List<NumberRuleSegmentEntity> segments = List.of(
                segment(1, "DATE", NumberRuleBuiltInVariables.SYSTEM_DATE_KEY, "yyyyMMdd", null, "-"),
                segment(2, "SEQUENCE", null, null, 3, ""));

        NumberSegmentRenderer.validate(segments, reference, NumberResetPeriod.NEVER, 1);

        assertEquals("20261201-001",
                NumberSegmentRenderer.render(segments, 1,
                        new NumberGenerationContext(null, null, null),
                        new NumberVariableResolverRegistry(List.of()), LocalDate.of(2026, 12, 1)));
    }

    @Test
    void dateMustCoverTheWholeResetPeriodUsingTheCounterSource() {
        var sequence = segment(2, "SEQUENCE", null, null, 5, "");
        var monthly = List.of(segment(1, "DATE", "bill.bizDate", "yyyyMM", null, "-"), sequence);
        NumberSegmentRenderer.validate(monthly, reference, NumberResetPeriod.MONTH, 1);
        NumberSegmentRenderer.validate(monthly, reference, NumberResetPeriod.YEAR, 1);
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(monthly, reference, NumberResetPeriod.DAY, 1));
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(
                segment(1, "DATE", "bill.bizDate", "yyyy", null, "-"), sequence), reference, NumberResetPeriod.MONTH, 1));
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(
                segment(1, "DATE", "system.date", "yyyyMMdd", null, "-"), sequence), reference, NumberResetPeriod.DAY, 1));
        NumberSegmentRenderer.validate(List.of(segment(1, "DATE", "system.date", "yyyy", null, "-"),
                segment(2, "DATE", "bill.bizDate", "yyyyMMdd", null, "-"),
                segment(3, "SEQUENCE", null, null, 5, "")), reference, NumberResetPeriod.DAY, 1);
    }

    @Test
    void onlyBasicDataRejectsPathSeparatorsInFixedValuesAndSeparators() {
        var category = new NumberReferenceDefinition(NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE,
                "feature", Set.of(NumberScopeType.CATEGORY), List.of());
        var sequence = segment(2, "SEQUENCE", null, null, 4, "");
        for (var fixed : List.of(segment(1, "FIXED", "BD/", null, null, ""),
                segment(1, "FIXED", "BD", null, null, "/"))) {
            var segments = List.of(fixed, sequence);
            assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(segments, category, NumberResetPeriod.NEVER, 1));
            NumberSegmentRenderer.validate(segments, reference, NumberResetPeriod.NEVER, 1);
        }
        NumberSegmentRenderer.validate(List.of(segment(1, "FIXED", "BD", null, null, "-"), sequence),
                category, NumberResetPeriod.NEVER, 1);
    }

    @Test
    void firstNumberIncludesAllDigitsOfTheStartingSequenceAndEachCategoryOccurrence() {
        var category = new NumberReferenceDefinition(NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE,
                "feature", Set.of(NumberScopeType.CATEGORY),
                List.of(new NumberVariableDefinition("category.number", "分类编码", NumberSegmentType.VARIABLE)));
        var fixed = List.of(segment(1, "FIXED", "N".repeat(63), null, null, ""),
                segment(2, "SEQUENCE", null, null, 1, ""));
        NumberSegmentRenderer.validate(fixed, category, NumberResetPeriod.NEVER, 9);
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(fixed, category, NumberResetPeriod.NEVER, 10));
        var repeated = List.of(segment(1, "VARIABLE", "category.number", null, null, "-"),
                segment(2, "VARIABLE", "category.number", null, null, "-"),
                segment(3, "SEQUENCE", null, null, 1, ""));
        assertEquals(30, NumberSegmentRenderer.validate(repeated, category, NumberResetPeriod.NEVER, 10).orElseThrow());
    }

    @Test
    void previewFitsEachVariableSampleIntoTheValidatedBudget() {
        var category = new NumberReferenceDefinition(NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE,
                "feature", Set.of(NumberScopeType.CATEGORY),
                List.of(new NumberVariableDefinition("category.number", "分类编码", NumberSegmentType.VARIABLE)));
        var fixed = segment(1, "FIXED", "N".repeat(60), null, null, "");
        var variable = segment(2, "VARIABLE", "category.number", null, null, "");
        var orgSegments = List.of(fixed, segment(2, "VARIABLE", "org.number", null, null, ""),
                segment(3, "SEQUENCE", null, null, 2, ""));
        assertEquals("N".repeat(60) + "OR01", NumberSegmentRenderer.preview(orgSegments, reference, NumberResetPeriod.NEVER, 1, () -> 0));
        assertEquals("N".repeat(60) + "CAT1", NumberSegmentRenderer.preview(
                List.of(fixed, variable, segment(3, "SEQUENCE", null, null, 1, "")), category, NumberResetPeriod.NEVER, 1, () -> 0));
        var repeated = List.of(fixed, variable, segment(3, "VARIABLE", "category.number", null, null, ""),
                segment(4, "SEQUENCE", null, null, 2, ""));
        assertEquals("N".repeat(60) + "CC01", NumberSegmentRenderer.preview(repeated, category, NumberResetPeriod.NEVER, 1, () -> 0));
        assertThrows(BizException.class, () -> NumberSegmentRenderer.preview(repeated, category, NumberResetPeriod.NEVER, 100, () -> 0));
    }

    @Test
    void previewAndSaveMeasureTheLongestOrganizationCode() {
        var segments = List.of(segment(1, "VARIABLE", "org.number", null, null, "-"),
                segment(2, "SEQUENCE", null, null, 5, ""));
        assertEquals("ORG-00001", NumberSegmentRenderer.preview(segments, reference, NumberResetPeriod.NEVER, 1, () -> 58));
        assertThrows(BizException.class, () -> NumberSegmentRenderer.preview(segments, reference, NumberResetPeriod.NEVER, 1, () -> 59));
    }

    @Test
    void periodicCategoryRuleRequiresSystemDateSegment() {
        var category = new NumberReferenceDefinition("category", "feature", Set.of(NumberScopeType.CATEGORY), List.of());
        var sequence = segment(1, "SEQUENCE", null, null, 4, "");
        assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(List.of(sequence), category, NumberResetPeriod.DAY, 1));
        NumberSegmentRenderer.validate(List.of(sequence), category, NumberResetPeriod.NEVER, 1);
        NumberSegmentRenderer.validate(List.of(
                segment(1, "DATE", NumberRuleBuiltInVariables.SYSTEM_DATE_KEY, "yyyyMMdd", null, "-"),
                segment(2, "SEQUENCE", null, null, 4, "")), category, NumberResetPeriod.DAY, 1);
    }

    @Test
    void permitsInteriorSpaceAndRefusesTrailingSeparatorAndOverlongPattern() {
        var sequence = segment(2, "SEQUENCE", null, null, 4, "");
        var segments = List.of(segment(1, "FIXED", "BD", null, null, " "), sequence);
        assertEquals("BD 0001", NumberSegmentRenderer.preview(segments, reference, NumberResetPeriod.NEVER, 1, () -> 0));
        for (String separator : List.of(" ", "-\t", "　", "\u00a0")) {
            sequence.setSeparator(separator);
            assertThrows(BizException.class, () -> NumberSegmentRenderer.preview(segments, reference, NumberResetPeriod.NEVER, 1, () -> 0));
            assertThrows(BizException.class, () -> NumberSegmentRenderer.validate(segments, reference, NumberResetPeriod.NEVER, 1));
        }
        var repeated = new java.util.ArrayList<NumberRuleSegmentEntity>();
        for (int sort = 1; sort < 20; sort++) {
            repeated.add(segment(sort, "VARIABLE", "org.number", null, null, ""));
        }
        repeated.add(segment(20, "SEQUENCE", null, null, 4, ""));
        assertThrows(BizException.class, () -> NumberSegmentRenderer.preview(repeated, reference, NumberResetPeriod.NEVER, 1, () -> 0));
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
