package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.workflow.WorkflowDelivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class PublicationImpactTests {
    private static final String BILL = "demo.office.expense";
    private static final String REPORT = "demo.office.expense_count";
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final ConversionDelivery rules = mock(ConversionDelivery.class);
    private final ReportDelivery reports = mock(ReportDelivery.class);
    private final PublicationImpact impact = new PublicationImpact(rules, reports, mock(sm.domain.sys.development.billprint.contract.PrintDelivery.class), beans.getBeanProvider(WorkflowDelivery.class));

    @Test
    void dependenciesBlockSinglePublicationAndOnlyAuthorizedOperatorsCanSeeKeys() {
        when(rules.affected(Set.of(BILL))).thenReturn(List.of("createExpense"));
        when(reports.affected(Set.of(BILL))).thenReturn(List.of(REPORT));
        try (var permissions = mockStatic(StpUtil.class)) {
            assertThat(impact.issues(BILL)).hasSize(2).allSatisfy(issue -> assertThat(issue).contains("协同发布").doesNotContain("createExpense", REPORT));
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            assertThat(impact.issues(BILL)).anyMatch(issue -> issue.contains("createExpense")).anyMatch(issue -> issue.contains(REPORT));
            assertThat(impact.issues(Set.of(BILL), List.of("createExpense"), List.of(REPORT), Set.of())).isEmpty();
        }
    }

    @Test
    void includingTheRuleDoesNotAuthorizeAnApprovalSwitchOrRevealTheBinding() {
        var workflow = mock(WorkflowDelivery.class);
        beans.registerSingleton("workflow", workflow);
        when(rules.affected(Set.of(BILL))).thenReturn(List.of("createExpense"));
        when(workflow.impacts(Set.of(BILL), Set.of("createExpense"))).thenReturn(List.of("财务部报销审核"));
        assertThat(impact.issues(Set.of(BILL), List.of("createExpense"), List.of(), Set.of())).singleElement()
                .satisfies(issue -> assertThat(issue).contains("审批方案").doesNotContain("财务部报销审核"));
    }
}
