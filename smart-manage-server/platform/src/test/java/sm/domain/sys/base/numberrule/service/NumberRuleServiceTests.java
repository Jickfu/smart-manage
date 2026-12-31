package sm.domain.sys.base.numberrule.service;

import java.util.List;
import java.util.Set;

import jakarta.validation.Validation;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.basicdata.constant.BasicDataPermission;
import sm.domain.sys.base.basicdata.service.BasicDataNumberReferenceProvider;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.model.form.NumberRulePreviewForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSaveForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSegmentForm;
import sm.domain.sys.base.numberrule.model.vo.NumberReferenceVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleUsageVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NumberRuleServiceTests {
    @Test
    void onlyCategoryReadersReceiveTheNamesAndIdentifiers() {
        var rules = mock(NumberRuleMapper.class);
        var service = new NumberRuleService(rules, null, null, null, null);
        var rule = new NumberRuleVO();
        rule.setRuleKey("test");
        rule.setDefaultRule(true);
        rule.setHasCounter(false);
        when(rules.selectDetailById(1L)).thenReturn(rule);
        when(rules.selectCategoryCounts("test")).thenReturn(new NumberRuleMapper.CategoryCounts(1, 1));
        try (var permissions = mockStatic(StpUtil.class)) {
            var hidden = service.usage(1L);
            assertFalse(hidden.categoriesVisible());
            assertTrue(hidden.categories().isEmpty());
            assertEquals(1, hidden.automaticCount());
            assertEquals(1, hidden.manualCount());
            verify(rules, never()).selectBoundCategories("test");

            permissions.when(() -> StpUtil.hasPermission(BasicDataPermission.LIST)).thenReturn(true);
            when(rules.selectBoundCategories("test")).thenReturn(List.of(
                    new NumberRuleUsageVO.Category(11L, "a", "手工", "MANUAL", true),
                    new NumberRuleUsageVO.Category(12L, "b", "自动", "AUTO_LOCKED", false)));
            var visible = service.usage(1L);
            assertTrue(visible.categoriesVisible());
            assertEquals(1, visible.automaticCount());
            assertEquals(1, visible.manualCount());
            assertEquals(2, visible.categories().size());
        }
    }

    @Test
    void referenceScopesAreStableAndBasicDataCannotShareGlobalCounters() {
        var rules = mock(NumberRuleMapper.class);
        var reference = new NumberReferenceVO();
        reference.setReferenceKey("bill");
        reference.setFeatureKey("feature");
        when(rules.selectReferences()).thenReturn(List.of(reference));
        var registry = new NumberReferenceRegistry(mock(NumberReferenceMapper.class), List.of(() -> new NumberReferenceDefinition(
                "bill", "feature", Set.of(NumberScopeType.GLOBAL, NumberScopeType.ORG), List.of())));
        var service = new NumberRuleService(rules, null, null, null, registry);
        assertEquals(List.of("ORG", "GLOBAL"), List.copyOf(service.references().getFirst().getAllowedScopes()));
        assertEquals(Set.of(NumberScopeType.CATEGORY), new BasicDataNumberReferenceProvider().definition().allowedScopes());
    }

    @Test
    void previewAndSaveRejectNullElementsBeforeMapping() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var segments = java.util.Collections.<NumberRuleSegmentForm>singletonList(null);
            assertFalse(validator.validateValue(NumberRuleSaveForm.class, "segments", segments).isEmpty());
            assertFalse(validator.validateValue(NumberRulePreviewForm.class, "segments", segments).isEmpty());
        }
    }
}
