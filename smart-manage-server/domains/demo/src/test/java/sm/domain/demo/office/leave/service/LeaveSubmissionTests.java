package sm.domain.demo.office.leave.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.common.OfficeWorkflow;
import sm.domain.demo.office.leave.converter.LeaveConverterImpl;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentSnapshotMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.form.LeaveSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowSubmission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LeaveSubmissionTests {
    private final LeaveMapper mapper = mock(LeaveMapper.class);
    private final CurrentUserContext user = mock(CurrentUserContext.class);
    private final NumberGenerator numbers = mock(NumberGenerator.class);
    private final AttachmentGateway attachments = mock(AttachmentGateway.class);
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final LeaveTxService commands = new LeaveTxService(mapper, mock(LeaveAttachmentEntryMapper.class),
            mock(LeaveAttachmentSnapshotMapper.class), new LeaveConverterImpl(), new LeaveDataScope((resource, action) -> new DataScope(false, true, Set.of(), 7L)), user, numbers, attachments, beans.getBeanProvider(WorkflowSubmission.class), JsonMapper.builder().build(), mock(OfficeReferenceReader.class));

    @Test
    void mandatorySubmissionWithoutProviderLeavesDraftUntouched() {
        var failure = assertThrows(BizException.class, () -> commands.submit(sample()));
        assertThat(failure.getMessage()).contains("未安装工作流");
        verifyNoInteractions(mapper, numbers, attachments);
    }

    @Test
    void changedOrganizationIsRejectedBeforeNumbering() {
        when(user.getOrgId()).thenReturn(2L);
        assertThrows(BizException.class, () -> commands.save(sample()));
        verifyNoInteractions(mapper, numbers, attachments);
    }

    @Test
    void independentDraftDoesNotRequireWorkflow() {
        when(user.getOrgId()).thenReturn(1L);
        when(user.getUserId()).thenReturn(7L);
        when(numbers.nextNumber(any(), any())).thenReturn("LV-1");
        when(mapper.insert(any(LeaveEntity.class))).thenAnswer(invocation -> {
            LeaveEntity entity = invocation.getArgument(0);
            assertThat(entity.getBillStatus()).isEqualTo("A");
            assertThat(entity.getApplicantId()).isEqualTo(7L);
            entity.setId(42L);
            return 1;
        });
        assertThat(commands.save(sample())).isEqualTo(42L);
    }

    @Test
    void intentDigestTracksUserInputAndIgnoresSessionMapOrdering() {
        var form = sample();
        form.setAttachmentUploadSessions(Map.of(8L, "second", 7L, "first"));
        var digest = OfficeWorkflow.fingerprint(form);
        form.setAttachmentUploadSessions(Map.of(7L, "first", 8L, "second"));
        assertThat(OfficeWorkflow.fingerprint(form)).isEqualTo(digest);
        form.setDays(new BigDecimal("4.50"));
        assertThat(OfficeWorkflow.fingerprint(form)).isNotEqualTo(digest);
    }

    static LeaveSubmitForm sample() {
        var form = new LeaveSubmitForm();
        form.setClientKey(UUID.randomUUID().toString());
        form.setExpectedOrgId(1L);
        form.setBizDate(LocalDate.of(2026, 1, 1));
        form.setStartTime(LocalDateTime.of(2026, 1, 2, 9, 0));
        form.setEndTime(form.getStartTime().plusDays(4));
        form.setLeaveType("PERSONAL");
        form.setDays(new BigDecimal("4.00"));
        form.setReason("请假样板");
        form.setRequestId(UUID.randomUUID());
        return form;
    }
}
