package sm.domain.demo.office.travel.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.travel.converter.TravelConverterImpl;
import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.domain.demo.office.travel.mapper.TravelCostMapper;
import sm.domain.demo.office.travel.mapper.TravelMapper;
import sm.domain.demo.office.travel.model.entity.TravelCostEntity;
import sm.domain.demo.office.travel.model.entity.TravelEntity;
import sm.domain.demo.office.travel.model.form.TravelCostForm;
import sm.domain.demo.office.travel.model.form.TravelSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowSubmission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TravelSubmissionTests {
    private final CurrentUserContext user = mock(CurrentUserContext.class);
    private final TravelMapper travel = mock(TravelMapper.class);
    private final TravelCostMapper costs = mock(TravelCostMapper.class);
    private final NumberGenerator numbers = mock(NumberGenerator.class);
    private final WorkflowSubmission workflow = mock(WorkflowSubmission.class);
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final TravelResource resource = new TravelResource((type, action) -> new DataScope(false, true, Set.of(), 7L));
    private final TravelTxService commands = commandsWithScope(resource);

    private TravelTxService commandsWithScope(TravelResource scope) {
        return new TravelTxService(travel, mock(ExpenseMapper.class), costs, scope, mock(ExpenseResource.class), user,
                numbers, new TravelConverterImpl(), mock(AttachmentGateway.class), beans.getBeanProvider(WorkflowSubmission.class), JsonMapper.builder().build(), mock(OfficeReferenceReader.class));
    }

    @Test
    void directSubmissionUsesOneVerifiedOrganizationForNumberingStorageAndWorkflow() {
        beans.registerSingleton("workflow", workflow);
        var form = sample();
        // 另一页签在校验后切换组织，后续取号、写入和审批不应重新读取会话组织。
        when(user.getOrgId()).thenReturn(1L, 2L);
        when(user.getUserId()).thenReturn(7L);
        when(numbers.nextNumber(any(), any())).thenReturn("TR-1", "TR-2");
        when(travel.exists(any())).thenReturn(true, false);
        when(travel.insert(any(TravelEntity.class))).thenAnswer(invocation -> {
            TravelEntity entity = invocation.getArgument(0);
            assertThat(entity.getOrgId()).isEqualTo(1L);
            assertThat(entity.getNumber()).isEqualTo("TR-2");
            entity.setId(42L);
            return 1;
        });
        when(costs.insert(any(TravelCostEntity.class))).thenReturn(1);
        when(workflow.submit(any())).thenReturn(100L);
        when(travel.updateById(any(TravelEntity.class))).thenReturn(1);
        assertThat(commands.submit(form)).isEqualTo(42L);
        verify(user).getOrgId();
        verify(numbers, org.mockito.Mockito.times(2)).nextNumber(TravelNumberReferenceProvider.REFERENCE, NumberGenerationContext.forOrganization(1L, form.getBizDate()));
        verify(workflow).submit(argThat(command -> command.orgId().equals(1L)
                && "42".equals(command.variables().get("travel.id"))
                && form.getStartDate().toString().equals(command.variables().get("travel.startDate"))
                && form.getEndDate().toString().equals(command.variables().get("travel.endDate"))));
    }

    @Test
    void outOfScopeCreationFailsBeforeNumberAllocation() {
        when(user.getOrgId()).thenReturn(1L);
        when(user.getUserId()).thenReturn(7L);
        var restricted = commandsWithScope(new TravelResource((type, action) -> new DataScope(false, false, Set.of(), 7L)));
        var failure = assertThrows(BizException.class, () -> restricted.save(sample()));
        assertThat(failure.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
        verifyNoInteractions(numbers, travel, costs);
    }

    @Test
    void outOfScopeDraftDoesNotRevealItsCurrentVersion() {
        var form = sample();
        form.setId(42L);
        form.setVersion(1);
        var draft = new TravelEntity();
        draft.setApplicantId(7L);
        draft.setOrgId(1L);
        draft.setVersion(2);
        draft.setClientKey(form.getClientKey().toString());
        when(travel.selectOne(any())).thenReturn(draft);
        when(user.getUserId()).thenReturn(7L);
        var restricted = commandsWithScope(new TravelResource((type, action) -> new DataScope(false, false, Set.of(), 7L)));
        var failure = assertThrows(BizException.class, () -> restricted.save(form));
        assertThat(failure.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
        verify(travel).selectOne(any());
        verify(travel, never()).updateById(any(TravelEntity.class));
        verifyNoInteractions(numbers, costs, workflow);
    }

    @Test
    void maximumAllowedCostRowsFitTheTotalAndZeroIsRejected() {
        var cost = sample().getEntries().getFirst();
        cost.setAmount("99999999999999.99");
        assertThat(TravelTxService.total(Collections.nCopies(100, cost))).isEqualByComparingTo(new BigDecimal("9999999999999999.00"));
        cost.setAmount("0.00");
        assertThrows(BizException.class, () -> TravelTxService.total(List.of(cost)));
    }

    @Test
    void changedOrganizationBlocksNewDraftBeforeNumbering() {
        when(user.getOrgId()).thenReturn(2L);
        var failure = assertThrows(BizException.class, () -> commands.save(sample()));
        assertThat(failure.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode());
        verifyNoInteractions(numbers, travel, costs, workflow);
    }

    private TravelSubmitForm sample() {
        var form = new TravelSubmitForm();
        form.setRequestId(UUID.randomUUID());
        form.setClientKey(UUID.randomUUID());
        form.setExpectedOrgId(1L);
        form.setBizDate(LocalDate.of(2026, 1, 1));
        form.setStartDate(form.getBizDate());
        form.setEndDate(form.getBizDate());
        form.setDeparture("上海");
        form.setDestination("杭州");
        form.setReason("出差样板");
        var cost = new TravelCostForm();
        cost.setCostDate(form.getBizDate());
        cost.setItem("交通");
        cost.setAmount("100.00");
        form.setEntries(List.of(cost));
        return form;
    }
}
