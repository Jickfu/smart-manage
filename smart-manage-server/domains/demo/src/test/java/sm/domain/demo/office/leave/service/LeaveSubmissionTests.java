package sm.domain.demo.office.leave.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.converter.LeaveConverterImpl;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentSnapshotMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentSnapshotEntity;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.form.LeaveDeleteForm;
import sm.domain.demo.office.leave.model.form.LeaveSubmitForm;
import sm.domain.demo.office.leave.model.vo.LeaveDetailVO;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowSubmission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class LeaveSubmissionTests {
    private final LeaveMapper mapper = mock(LeaveMapper.class);
    private final CurrentUserContext user = mock(CurrentUserContext.class);
    private final NumberGenerator numbers = mock(NumberGenerator.class);
    private final AttachmentGateway attachments = mock(AttachmentGateway.class);
    private final LeaveAttachmentEntryMapper entries = mock(LeaveAttachmentEntryMapper.class);
    private final LeaveAttachmentSnapshotMapper snapshots = mock(LeaveAttachmentSnapshotMapper.class);
    private final WorkflowSubmission workflow = mock(WorkflowSubmission.class);
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final JsonMapper json = JsonMapper.builder().build();
    private final BillMutationListener mutations = mock(BillMutationListener.class);
    private final LeaveTxService commands = commandsWithScope(new LeaveDataScope((resource, action) -> new DataScope(false, true, Set.of(), 7L)));

    private LeaveTxService commandsWithScope(LeaveDataScope scope) {
        var writer = new LeaveWriter(mapper, entries, scope, user, numbers);
        return new LeaveTxService(mapper, entries, snapshots, new LeaveConverterImpl(), writer, attachments,
                beans.getBeanProvider(WorkflowSubmission.class), json, mock(OfficeReferenceReader.class), List.of(mutations));
    }

    @Test
    void downstreamLinksBlockDeletionBeforeClearingAttachments() {
        var form = draftWithMaterial();
        var command = new LeaveDeleteForm(form.getId(), form.getVersion());
        // 本人数据范围可能覆盖其他组织，关联必须按单据实际归属查找。
        when(user.getOrgId()).thenReturn(2L);
        doThrow(new BizException(ResultEnum.DATA_CONFLICT, "存在下游单据")).when(mutations).deleting("demo.office.leave", 42L, 1L);
        var rejection = assertThrows(BizException.class, () -> commands.delete(command));
        assertThat(rejection.getMessage()).contains("存在下游单据");
        verify(mutations).deleting("demo.office.leave", 42L, 1L);
        verifyNoInteractions(attachments, entries);
        verify(mapper, never()).deleteById(42L);
    }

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
        when(numbers.nextNumber(any(), any())).thenReturn("LV-1", "LV-2");
        when(mapper.exists(any())).thenReturn(true, false);
        when(mapper.insert(any(LeaveEntity.class))).thenAnswer(invocation -> {
            LeaveEntity entity = invocation.getArgument(0);
            assertThat(entity.getNumber()).isEqualTo("LV-2");
            assertThat(entity.getBillStatus()).isEqualTo("A");
            assertThat(entity.getApplicantId()).isEqualTo(7L);
            entity.setId(42L);
            return 1;
        });
        assertThat(commands.save(sample())).isEqualTo(42L);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unchangedMaterialsRequireOnlySubmissionScopeAndSurviveRetry(boolean omitSelection) {
        var form = draftWithMaterial();
        if (!omitSelection) {
            form.setAttachmentIds(List.of(92L));
        }
        var digest = WorkflowSubmission.fingerprint(form);
        var original = new AttachmentReference();
        original.setId(92L);
        when(attachments.listForAggregate(LeaveResourceRegistration.RESOURCE_TYPE, "42")).thenReturn(List.of(original));
        when(mapper.updateById(any(LeaveEntity.class))).thenReturn(1);
        when(snapshots.insert(any(LeaveAttachmentSnapshotEntity.class))).thenReturn(1);
        when(workflow.submit(any())).thenReturn(100L);
        var submitOnly = commandsWithScope(new LeaveDataScope((resource, action) -> new DataScope(false, "SUBMIT".equals(action), Set.of(), 7L)));
        try (var login = mockStatic(StpUtil.class)) {
            assertThat(submitOnly.submit(form)).isEqualTo(42L);
            assertThat(WorkflowSubmission.fingerprint(form)).isEqualTo(digest);
            when(workflow.findSubmission(form.getRequestId(), digest)).thenReturn(new WorkflowSubmission.Receipt(LeaveResourceRegistration.BUSINESS_TYPE, 42L, 100L));
            assertThat(submitOnly.submit(form)).isEqualTo(42L);
            login.verifyNoInteractions();
        }
        verify(workflow).submit(argThat(command -> json.readValue(command.snapshot(), LeaveDetailVO.class).getAttachments().equals(List.of(original))));
        verify(snapshots).insert(argThat((LeaveAttachmentSnapshotEntity entry) -> entry.getAttachmentId().equals(92L) && entry.getInstanceId().equals(100L)));
        verify(attachments).listForAggregate(LeaveResourceRegistration.RESOURCE_TYPE, "42");
        verify(entries).selectAttachmentIds(42L);
        verifyNoMoreInteractions(entries, attachments);
    }

    @Test
    void outOfScopeDraftDoesNotRevealItsCurrentVersion() {
        var form = draftWithMaterial();
        form.setVersion(0);
        var restricted = commandsWithScope(new LeaveDataScope((resource, action) -> new DataScope(false, false, Set.of(), 7L)));

        var failure = assertThrows(BizException.class, () -> restricted.save(form));

        assertThat(failure.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
        verify(mapper).selectOne(any());
        verifyNoMoreInteractions(mapper);
        verifyNoInteractions(numbers, entries, attachments, snapshots, workflow);
    }

    @Test
    void submittingANewAttachmentRequiresSavePermissionBeforeNumbering() {
        beans.registerSingleton("workflow", workflow);
        var form = sample();
        form.setAttachmentIds(List.of(92L));
        form.setAttachmentUploadSessions(Map.of(92L, "upload"));
        when(user.getOrgId()).thenReturn(1L);
        when(user.getUserId()).thenReturn(7L);
        try (var login = mockStatic(StpUtil.class)) {
            login.when(() -> StpUtil.checkPermission(LeavePermission.SAVE)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> commands.submit(form));
        }
        verifyNoInteractions(numbers, entries, snapshots, attachments);
        verify(mapper, never()).insert(any(LeaveEntity.class));
        verify(workflow, never()).submit(any());
    }

    @Test
    void clearingMaterialsRequiresSavePermissionBeforeWriting() {
        var form = draftWithMaterial();
        String original = WorkflowSubmission.fingerprint(form);
        form.setAttachmentIds(List.of());
        assertThat(WorkflowSubmission.fingerprint(form)).isNotEqualTo(original);
        try (var login = mockStatic(StpUtil.class)) {
            login.when(() -> StpUtil.checkPermission(LeavePermission.SAVE)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> commands.submit(form));
        }
        verifyNoMaterialWrites();
    }

    @Test
    void replacementRequiresSaveScopeBeforeConfirmingUploads() {
        var form = draftWithMaterial();
        form.setAttachmentIds(List.of(93L));
        form.setAttachmentUploadSessions(Map.of(93L, "replacement"));
        var submitOnly = commandsWithScope(new LeaveDataScope((resource, action) -> new DataScope(false, "SUBMIT".equals(action), Set.of(), 7L)));
        try (var login = mockStatic(StpUtil.class)) {
            var failure = assertThrows(BizException.class, () -> submitOnly.submit(form));
            assertThat(failure.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
            login.verify(() -> StpUtil.checkPermission(LeavePermission.SAVE));
        }
        verifyNoMaterialWrites();
    }

    private LeaveSubmitForm draftWithMaterial() {
        beans.registerSingleton("workflow", workflow);
        var form = sample();
        form.setId(42L);
        form.setVersion(1);
        var draft = new LeaveEntity();
        draft.setId(form.getId());
        draft.setClientKey(form.getClientKey());
        draft.setVersion(form.getVersion());
        draft.setBillStatus("A");
        draft.setOrgId(1L);
        draft.setApplicantId(7L);
        when(user.getUserId()).thenReturn(7L);
        when(mapper.selectOne(any())).thenReturn(draft);
        when(mapper.selectById(42L)).thenReturn(draft);
        when(entries.selectAttachmentIds(42L)).thenReturn(Set.of(92L));
        return form;
    }

    private void verifyNoMaterialWrites() {
        verify(mapper, never()).updateById(any(LeaveEntity.class));
        verify(entries).selectAttachmentIds(42L);
        verifyNoMoreInteractions(entries);
        verifyNoInteractions(snapshots, attachments);
        verify(workflow, never()).submit(any());
    }

    @Test
    void intentDigestTracksUserInputAndIgnoresSessionMapOrdering() {
        var form = sample();
        form.setAttachmentUploadSessions(Map.of(8L, "second", 7L, "first"));
        var digest = WorkflowSubmission.fingerprint(form);
        form.setAttachmentUploadSessions(Map.of(7L, "first", 8L, "second"));
        assertThat(WorkflowSubmission.fingerprint(form)).isEqualTo(digest);
        form.setDays(new BigDecimal("4.50"));
        assertThat(WorkflowSubmission.fingerprint(form)).isNotEqualTo(digest);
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
