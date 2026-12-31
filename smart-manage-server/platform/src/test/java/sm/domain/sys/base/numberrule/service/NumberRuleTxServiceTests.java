package sm.domain.sys.base.numberrule.service;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.contract.model.NumberSegmentType;
import sm.domain.sys.base.numberrule.contract.model.NumberVariableDefinition;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.entity.NumberReferenceEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.domain.sys.base.numberrule.model.form.NumberRuleDefaultForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSaveForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSegmentForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleStatusForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NumberRuleTxServiceTests {
    @Test
    void disablingAnActivelyReferencedRuleIsRejected() {
        NumberRuleMapper mapper = mock(NumberRuleMapper.class);
        NumberRuleEntity rule = rule(true);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(rule));
        when(mapper.countDefaultReferences("rule")).thenReturn(1L);
        NumberRuleTxService service = service(mapper);

        assertThrows(BizException.class, () -> service.updateEnabled(List.of(new NumberRuleStatusForm.Item(1L, 0)), false));
    }

    @Test
    void enablingOrSelectingAnOldInvalidBasicDataRuleRequiresRepairFirst() {
        var mapper = mock(NumberRuleMapper.class);
        var segmentMapper = mock(NumberRuleSegmentMapper.class);
        var rule = rule(false);
        rule.setReferenceKey(NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE);
        rule.setResetPeriod("NEVER");
        rule.setStartValue(1L);
        var segment = new NumberRuleSegmentEntity();
        segment.setRuleKey(rule.getRuleKey());
        segment.setSegmentType("SEQUENCE");
        segment.setLength(4);
        segment.setSort(1);
        segment.setSeparator("/");
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(rule));
        when(segmentMapper.selectList(any())).thenReturn(List.of(segment));
        var registry = new NumberReferenceRegistry(mock(NumberReferenceMapper.class), List.of(() -> new NumberReferenceDefinition(
                rule.getReferenceKey(), "feature", Set.of(NumberScopeType.CATEGORY), List.of(
                        new NumberVariableDefinition("category.number", "分类编码", NumberSegmentType.VARIABLE)))));
        var service = new NumberRuleTxService(mapper, mock(NumberReferenceMapper.class), segmentMapper, registry);

        assertTrue(assertThrows(BizException.class, () -> service.updateEnabled(List.of(new NumberRuleStatusForm.Item(1L, 0)), true))
                .getMessage().contains("路径分隔符"));
        rule.setEnabled(true);
        assertTrue(assertThrows(BizException.class, () -> service.setDefault(new NumberRuleDefaultForm(1L, 0, 0)))
                .getMessage().contains("路径分隔符"));

        var variable = new NumberRuleSegmentEntity();
        variable.setRuleKey(rule.getRuleKey());
        variable.setSort(1);
        variable.setSegmentType("VARIABLE");
        variable.setValue("category.number");
        segment.setSort(2);
        segment.setSeparator("");
        when(segmentMapper.selectList(any())).thenReturn(List.of(variable, segment));
        when(mapper.selectAutomaticCategoryNumbers(Set.of(rule.getRuleKey()))).thenReturn(
                List.of(new NumberRuleMapper.CategoryNumber("rule", "north/east")),
                List.of(new NumberRuleMapper.CategoryNumber("rule", "N".repeat(61))));
        assertTrue(assertThrows(BizException.class, () -> service.setDefault(new NumberRuleDefaultForm(1L, 0, 0)))
                .getMessage().contains("路径分隔符"));
        assertTrue(assertThrows(BizException.class, () -> service.updateEnabled(List.of(new NumberRuleStatusForm.Item(1L, 0)), true))
                .getMessage().contains("64个字符"));
    }

    @Test
    void changingStartValueRechecksActualNumbersOfBoundCategories() {
        var mapper = mock(NumberRuleMapper.class);
        var references = mock(NumberReferenceMapper.class);
        var rule = rule(true);
        rule.setVersion(0);
        rule.setScopeType("CATEGORY");
        rule.setReferenceKey(NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE);
        var reference = new NumberReferenceEntity();
        reference.setReferenceKey(rule.getReferenceKey());
        when(references.selectOne(any())).thenReturn(reference);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(rule));
        when(mapper.selectAutomaticCategoryNumbers(Set.of("rule")))
                .thenReturn(List.of(new NumberRuleMapper.CategoryNumber("rule", "N".repeat(63))));
        var registry = new NumberReferenceRegistry(mock(NumberReferenceMapper.class), List.of(() -> new NumberReferenceDefinition(
                rule.getReferenceKey(), "feature", Set.of(NumberScopeType.CATEGORY), List.of(
                        new NumberVariableDefinition("category.number", "分类编码", NumberSegmentType.VARIABLE)))));
        var service = new NumberRuleTxService(mapper, references, mock(NumberRuleSegmentMapper.class), registry);
        var form = new NumberRuleSaveForm();
        form.setId(1L);
        form.setVersion(0);
        form.setRuleKey("rule");
        form.setReferenceKey(rule.getReferenceKey());
        form.setName("规则");
        form.setScopeType("CATEGORY");
        form.setResetPeriod("NEVER");
        form.setStartValue(10);
        var variable = new NumberRuleSegmentForm();
        variable.setSort(1);
        variable.setSegmentType("VARIABLE");
        variable.setValue("category.number");
        var sequence = new NumberRuleSegmentForm();
        sequence.setSort(2);
        sequence.setSegmentType("SEQUENCE");
        sequence.setLength(1);
        form.setSegments(List.of(variable, sequence));
        assertTrue(assertThrows(BizException.class, () -> service.save(form)).getMessage().contains("64个字符"));
    }

    @Test
    void disabledRuleCannotBecomeReferenceDefault() {
        NumberRuleMapper mapper = mock(NumberRuleMapper.class);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(rule(false)));

        assertThrows(BizException.class, () -> service(mapper).setDefault(new NumberRuleDefaultForm(1L, 0, 0)));
    }

    @Test
    void staleRuleOrReferenceCannotBeConfirmed() {
        var mapper = mock(NumberRuleMapper.class);
        var rule = rule(true);
        rule.setReferenceKey("reference");
        rule.setResetPeriod("NEVER");
        rule.setStartValue(1L);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(rule));
        var references = mock(NumberReferenceMapper.class);
        var reference = new NumberReferenceEntity();
        reference.setVersion(2);
        when(references.selectOne(any())).thenReturn(reference);
        var segments = mock(NumberRuleSegmentMapper.class);
        var sequence = new NumberRuleSegmentEntity();
        sequence.setRuleKey("rule");
        sequence.setSegmentType("SEQUENCE");
        sequence.setLength(4);
        sequence.setSort(1);
        when(segments.selectList(any())).thenReturn(List.of(sequence));
        var registry = new NumberReferenceRegistry(mock(NumberReferenceMapper.class), List.of(() -> new NumberReferenceDefinition(
                "reference", "feature", Set.of(NumberScopeType.CATEGORY), List.of())));
        var commands = new NumberRuleTxService(mapper, references, segments, registry);
        assertThrows(BizException.class, () -> commands.updateEnabled(List.of(new NumberRuleStatusForm.Item(1L, 1)), false));
        assertThrows(BizException.class, () -> commands.setDefault(new NumberRuleDefaultForm(1L, 1, 2)));
        assertTrue(assertThrows(BizException.class, () -> commands.setDefault(new NumberRuleDefaultForm(1L, 0, 1)))
                .getMessage().contains("默认规则已变化"));
        rule.setScopeType("GLOBAL");
        assertTrue(assertThrows(BizException.class, () -> commands.setDefault(new NumberRuleDefaultForm(1L, 0, 2)))
                .getMessage().contains("作用域"));
        assertTrue(assertThrows(BizException.class, () -> commands.updateEnabled(List.of(new NumberRuleStatusForm.Item(1L, 0)), true))
                .getMessage().contains("作用域"));
    }

    private NumberRuleTxService service(NumberRuleMapper mapper) {
        return new NumberRuleTxService(mapper, mock(NumberReferenceMapper.class),
                mock(NumberRuleSegmentMapper.class), new NumberReferenceRegistry(mock(NumberReferenceMapper.class), List.of()));
    }

    private NumberRuleEntity rule(boolean enabled) {
        NumberRuleEntity rule = new NumberRuleEntity();
        rule.setId(1L);
        rule.setScopeType("CATEGORY");
        rule.setVersion(0);
        rule.setRuleKey("rule");
        rule.setName("规则");
        rule.setEnabled(enabled);
        return rule;
    }
}
