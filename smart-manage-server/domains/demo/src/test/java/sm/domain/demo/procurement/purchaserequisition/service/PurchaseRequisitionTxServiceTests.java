package sm.domain.demo.procurement.purchaserequisition.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionPermission;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.numberrule.service.NumberGeneratorAccessor;
import sm.system.bill.StandardBillStatus;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAction;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PurchaseRequisitionTxServiceTests {

    private static PurchaseRequisitionTxService tx(CurrentUserContext context, PurchaseRequisitionMapper mapper,
            PurchaseRequisitionEntryMapper entries, AttachmentService attachments, NumberGeneratorAccessor numbers, PurchaseRequisitionDataScope scope) {
        var writer = new PurchaseRequisitionWriter(context, mapper, entries, numbers, scope);
        return new PurchaseRequisitionTxService(writer, mapper, entries, attachments, scope, List.of());
    }

    @ParameterizedTest
    @ValueSource(strings = {"001", "+1", "abc"})
    void attachmentBindingRejectsIdentifiersThatDoNotMatchTheBillKey(String resourceId) {
        var mapper = mock(PurchaseRequisitionMapper.class);
        var registration = new PurchaseRequisitionResourceRegistration(mapper, mock(PurchaseRequisitionDataScope.class));

        var failure = assertThrows(BizException.class, () -> registration.requireAllowed(resourceId, BusinessResourceAction.ATTACH));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), failure.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void newBillCanBeSubmittedWithoutSavingFirst() throws IOException {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntryMapper entryMapper = mock(PurchaseRequisitionEntryMapper.class);
        when(mapper.insert(any(PurchaseRequisitionEntity.class))).thenAnswer(invocation -> {
            PurchaseRequisitionEntity inserted = invocation.getArgument(0);
            inserted.setId(1L);
            return 1;
        });
        when(entryMapper.insert(any(PurchaseRequisitionEntryEntity.class))).thenReturn(1);
        PurchaseRequisitionEntity savedEntity = new PurchaseRequisitionEntity();
        savedEntity.setId(1L);
        savedEntity.setVersion(0);
        savedEntity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(savedEntity);
        when(mapper.update(any(PurchaseRequisitionEntity.class), any())).thenReturn(1);

        CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
        when(currentUserContext.getOrgId()).thenReturn(1L);
        when(currentUserContext.getUserId()).thenReturn(1L);
        AttachmentService attachmentService = mock(AttachmentService.class);
        NumberGeneratorAccessor numberGeneratorAccessor = mock(NumberGeneratorAccessor.class);
        when(numberGeneratorAccessor.nextNumber(any(), any())).thenReturn("PR-20260728-00001");
        PurchaseRequisitionDataScope dataScope = mock(PurchaseRequisitionDataScope.class);
        PurchaseRequisitionTxService service = tx(currentUserContext, mapper, entryMapper,
                attachmentService, numberGeneratorAccessor, dataScope);
        PurchaseRequisitionSubmitForm form = submitForm(null, null);
        form.setExpectedOrgId(1L);
        form.setAttachmentIds(List.of(99L));
        form.setAttachmentUploadSessions(Map.of(99L, "upload-session"));

        try (var login = mockStatic(StpUtil.class)) {
            assertEquals(1L, service.submit(form));
            login.verify(() -> StpUtil.checkPermission(PurchaseRequisitionPermission.SAVE));
        }

        verify(mapper).insert(any(PurchaseRequisitionEntity.class));
        verify(entryMapper).insert(any(PurchaseRequisitionEntryEntity.class));
        verify(mapper).update(any(PurchaseRequisitionEntity.class), any());
        verify(attachmentService).promoteForAggregate(any());
        verify(dataScope, times(1)).requireAllowed(any(PurchaseRequisitionEntity.class),
                org.mockito.ArgumentMatchers.eq(PurchaseRequisitionResourceRegistration.ACTION_SUBMIT));
        verify(dataScope).requireAllowed(any(PurchaseRequisitionEntity.class),
                org.mockito.ArgumentMatchers.eq(PurchaseRequisitionResourceRegistration.ACTION_SAVE));
        verify(dataScope, never()).requireAllowed(any(PurchaseRequisitionEntity.class),
                org.mockito.ArgumentMatchers.eq(PurchaseRequisitionResourceRegistration.ACTION_DELETE));
    }

    @Test
    void numberCollisionsAreBoundedAndNeverOverwriteExistingBills() {
        var mapper = mock(PurchaseRequisitionMapper.class);
        var numbers = mock(NumberGeneratorAccessor.class);
        var context = mock(CurrentUserContext.class);
        when(context.getOrgId()).thenReturn(1L);
        when(numbers.nextNumber(any(), any())).thenReturn("PR-001");
        when(mapper.exists(any())).thenReturn(true);
        var service = tx(context, mapper, mock(PurchaseRequisitionEntryMapper.class),
                mock(AttachmentService.class), numbers, mock(PurchaseRequisitionDataScope.class));
        var form = submitForm(null, null);
        form.setExpectedOrgId(1L);

        var failure = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), failure.getCode());
        verify(numbers, times(100)).nextNumber(any(), any());
        verify(mapper, never()).insert(any(PurchaseRequisitionEntity.class));
    }

    @Test
    void newBillChecksSaveScopeBeforeNumberingAndInsert() {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
        when(currentUserContext.getOrgId()).thenReturn(10L);
        when(currentUserContext.getUserId()).thenReturn(20L);
        NumberGeneratorAccessor numberGeneratorAccessor = mock(NumberGeneratorAccessor.class);
        PurchaseRequisitionDataScope dataScope = mock(PurchaseRequisitionDataScope.class);
        org.mockito.Mockito.doThrow(new BizException(ResultEnum.PERMISSION_ERROR, "无权访问该采购申请"))
                .when(dataScope).requireAllowed(any(PurchaseRequisitionEntity.class),
                        org.mockito.ArgumentMatchers.eq(PurchaseRequisitionResourceRegistration.ACTION_SAVE));
        PurchaseRequisitionTxService service = tx(currentUserContext, mapper,
                mock(PurchaseRequisitionEntryMapper.class), mock(AttachmentService.class), numberGeneratorAccessor, dataScope);

        var form = submitForm(null, null);
        form.setExpectedOrgId(10L);
        BizException failure = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), failure.getCode());

        verifyNoInteractions(numberGeneratorAccessor, mapper);
    }

    @Test
    void newBillRejectsMissingOrSwitchedOrganizationBeforeNumberingAndWriting() {
        var context = mock(CurrentUserContext.class);
        when(context.getOrgId()).thenReturn(10L);
        var mapper = mock(PurchaseRequisitionMapper.class);
        var entries = mock(PurchaseRequisitionEntryMapper.class);
        var attachments = mock(AttachmentService.class);
        var numbers = mock(NumberGeneratorAccessor.class);
        var service = tx(context, mapper, entries, attachments, numbers,
                mock(PurchaseRequisitionDataScope.class));
        var form = submitForm(null, null);
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
        form.setExpectedOrgId(context.getOrgId());
        // 另一个窗口切换同一会话的组织时，原窗口两种写入口都不得在新组织下取号。
        when(context.getOrgId()).thenReturn(20L);
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.submit(form)).getCode());
        verifyNoInteractions(mapper, entries, attachments, numbers);
    }

    @Test
    void existingCommandsCheckTheLockedBillBeforeRevealingItsStatus() {
        var mapper = mock(PurchaseRequisitionMapper.class);
        var entries = mock(PurchaseRequisitionEntryMapper.class);
        var attachments = mock(AttachmentService.class);
        var scope = mock(PurchaseRequisitionDataScope.class);
        var bill = new PurchaseRequisitionEntity();
        bill.setId(1L);
        bill.setBillStatus(StandardBillStatus.SUBMITTED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(bill);
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR)).when(scope).requireAllowed(any(), any());
        var service = tx(mock(CurrentUserContext.class), mapper, entries, attachments,
                mock(NumberGeneratorAccessor.class), scope);
        var form = submitForm(1L, 0);

        var order = inOrder(mapper, scope);
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
        order.verify(mapper).selectForUpdate(1L);
        order.verify(scope).requireAllowed(bill, PurchaseRequisitionResourceRegistration.ACTION_SAVE);
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> service.submit(form)).getCode());
        order.verify(mapper).selectForUpdate(1L);
        order.verify(scope).requireAllowed(bill, PurchaseRequisitionResourceRegistration.ACTION_SUBMIT);
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> service.deleteById(1L, 0)).getCode());
        order.verify(mapper).selectForUpdate(1L);
        order.verify(scope).requireAllowed(bill, PurchaseRequisitionResourceRegistration.ACTION_DELETE);
        verifyNoInteractions(entries, attachments);
    }

    @Test
    void submitOnlyAllowsExistingAttachmentsButAddingAnyRequiresSaveScope() {
        var mapper = mock(PurchaseRequisitionMapper.class);
        var entries = mock(PurchaseRequisitionEntryMapper.class);
        var attachments = mock(AttachmentService.class);
        var scope = mock(PurchaseRequisitionDataScope.class);
        var bill = new PurchaseRequisitionEntity();
        bill.setId(1L);
        bill.setVersion(0);
        bill.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(bill);
        when(mapper.updateById(bill)).thenReturn(1);
        when(mapper.update(any(PurchaseRequisitionEntity.class), any())).thenReturn(1);
        when(entries.insert(any(PurchaseRequisitionEntryEntity.class))).thenReturn(1);
        var existing = new AttachmentReference();
        existing.setId(99L);
        when(attachments.listForAggregate(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, "1")).thenReturn(List.of(existing));
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR)).when(scope).requireAllowed(bill, PurchaseRequisitionResourceRegistration.ACTION_SAVE);
        var service = tx(mock(CurrentUserContext.class), mapper, entries, attachments,
                mock(NumberGeneratorAccessor.class), scope);
        var form = submitForm(1L, 0);
        try (var login = mockStatic(StpUtil.class)) {
            // 不提供上传会话也不能把新附件当作已有附件。
            form.setAttachmentIds(List.of(99L, 100L));
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> service.submit(form)).getCode());
            login.verify(() -> StpUtil.checkPermission(PurchaseRequisitionPermission.SAVE));
            verify(mapper, never()).updateById(bill);
            verifyNoInteractions(entries);

            form.setAttachmentIds(List.of(99L));
            assertEquals(1L, service.submit(form));
            login.verifyNoMoreInteractions();
            verify(scope, times(2)).requireAllowed(bill, PurchaseRequisitionResourceRegistration.ACTION_SUBMIT);
            verify(entries).insert(any(PurchaseRequisitionEntryEntity.class));
        }
    }

    @Test
    void deleteRejectsStaleVersionBeforeWriting() {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntity entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity);

        PurchaseRequisitionTxService service = tx(
                mock(CurrentUserContext.class), mapper, mock(PurchaseRequisitionEntryMapper.class),
                mock(AttachmentService.class), mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));

        BizException exception = assertThrows(BizException.class, () -> service.deleteById(1L, 1));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), exception.getCode());
    }

    @Test
    void deleteCleansAggregateAttachmentsInSameCommand() throws IOException {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntryMapper entryMapper = mock(PurchaseRequisitionEntryMapper.class);
        AttachmentService attachmentService = mock(AttachmentService.class);
        PurchaseRequisitionEntity entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.delete(any())).thenReturn(1);
        PurchaseRequisitionTxService service = tx(
                mock(CurrentUserContext.class), mapper, entryMapper, attachmentService,
                mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));

        service.deleteById(1L, 2);

        verify(attachmentService).deleteForAggregate(
                PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, "1");
        verify(entryMapper).delete(any());
        verify(mapper).delete(any());
    }

    @Test
    void deleteReportsConflictWhenAtomicConditionNoLongerMatches() {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntity entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.delete(any())).thenReturn(0);

        PurchaseRequisitionTxService service = tx(
                mock(CurrentUserContext.class), mapper, mock(PurchaseRequisitionEntryMapper.class),
                mock(AttachmentService.class), mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));

        BizException exception = assertThrows(BizException.class, () -> service.deleteById(1L, 2));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), exception.getCode());
    }

    @Test
    void deleteRejectsSubmittedBillBeforeDeletingEntries() {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntryMapper entryMapper = mock(PurchaseRequisitionEntryMapper.class);
        PurchaseRequisitionEntity entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SUBMITTED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity);

        PurchaseRequisitionTxService service = tx(
                mock(CurrentUserContext.class), mapper, entryMapper, mock(AttachmentService.class),
                mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));

        BizException exception = assertThrows(BizException.class, () -> service.deleteById(1L, 2));
        assertEquals(ResultEnum.BILL_STATUS_ERROR.getCode(), exception.getCode());
        verify(entryMapper, never()).delete(any());
        verify(mapper, never()).delete(any());
    }

    @Test
    void submitRejectsStaleVersionBeforeWriting() {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntity entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity);

        PurchaseRequisitionTxService service = tx(
                mock(CurrentUserContext.class), mapper, mock(PurchaseRequisitionEntryMapper.class),
                mock(AttachmentService.class), mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));

        PurchaseRequisitionSubmitForm form = submitForm(1L, 1);
        BizException exception = assertThrows(BizException.class, () -> service.submit(form));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), exception.getCode());
    }

    @Test
    void submitReportsConflictWhenAtomicConditionNoLongerMatches() {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntryMapper entryMapper = mock(PurchaseRequisitionEntryMapper.class);
        PurchaseRequisitionEntity entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SAVED.getValue());
        PurchaseRequisitionEntity savedEntity = new PurchaseRequisitionEntity();
        savedEntity.setId(1L);
        savedEntity.setVersion(3);
        savedEntity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity, savedEntity);
        when(mapper.updateById(entity)).thenReturn(1);
        when(entryMapper.insert(any(PurchaseRequisitionEntryEntity.class))).thenReturn(1);
        when(mapper.update(any(PurchaseRequisitionEntity.class), any())).thenReturn(0);

        PurchaseRequisitionTxService service = tx(
                mock(CurrentUserContext.class), mapper, entryMapper, mock(AttachmentService.class),
                mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));

        PurchaseRequisitionSubmitForm form = submitForm(1L, 2);
        BizException exception = assertThrows(BizException.class, () -> service.submit(form));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), exception.getCode());
    }

    @Test
    void saveDoesNotSwallowEntryPersistenceFailure() {
        PurchaseRequisitionMapper mapper = mock(PurchaseRequisitionMapper.class);
        PurchaseRequisitionEntryMapper entryMapper = mock(PurchaseRequisitionEntryMapper.class);
        PurchaseRequisitionEntity entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);
        when(entryMapper.insert(any(PurchaseRequisitionEntryEntity.class))).thenReturn(0);

        PurchaseRequisitionEntryForm entryForm = new PurchaseRequisitionEntryForm();
        entryForm.setMaterialName("测试物料");
        entryForm.setUnit("件");
        entryForm.setQuantity(BigDecimal.ONE);
        PurchaseRequisitionSaveForm form = new PurchaseRequisitionSaveForm();
        form.setId(1L);
        form.setVersion(2);
        form.setSubject("测试采购申请");
        form.setBizDate(LocalDate.of(2026, 7, 28));
        form.setEntries(List.of(entryForm));

        PurchaseRequisitionTxService service = tx(
                mock(CurrentUserContext.class), mapper, entryMapper, mock(AttachmentService.class),
                mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));

        BizException exception = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.PERSISTENCE_ERROR.getCode(), exception.getCode());
        verify(mapper).updateById(entity);
        // 只有明确移除的已保存明细才执行删除。
        verify(entryMapper, never()).delete(any());
    }

    @Test
    void attachmentFailuresKeepCauseWithoutExposingDetails() throws IOException {
        var mapper = mock(PurchaseRequisitionMapper.class);
        var entries = mock(PurchaseRequisitionEntryMapper.class);
        var attachments = mock(AttachmentService.class);
        var entity = new PurchaseRequisitionEntity();
        entity.setId(1L);
        entity.setVersion(2);
        entity.setBillStatus(StandardBillStatus.SAVED.getValue());
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.updateById(any(PurchaseRequisitionEntity.class))).thenReturn(1);
        when(entries.insert(any(PurchaseRequisitionEntryEntity.class))).thenReturn(1);
        var failure = new IOException("private-storage-path diagnostic");
        org.mockito.Mockito.doThrow(failure).when(attachments).deleteForAggregate(any(), any());
        org.mockito.Mockito.doThrow(failure).when(attachments).promoteForAggregate(any());
        var service = tx(mock(CurrentUserContext.class), mapper, entries,
                attachments, mock(NumberGeneratorAccessor.class), mock(PurchaseRequisitionDataScope.class));
        var deletion = assertThrows(BizException.class, () -> service.deleteById(1L, 2));
        org.junit.jupiter.api.Assertions.assertSame(failure, deletion.getCause());
        org.junit.jupiter.api.Assertions.assertFalse(deletion.getMessage().contains("private-storage-path"));
        var form = submitForm(1L, 2);
        form.setAttachmentIds(List.of(99L));
        var promotion = assertThrows(BizException.class, () -> service.save(form));
        org.junit.jupiter.api.Assertions.assertSame(failure, promotion.getCause());
        org.junit.jupiter.api.Assertions.assertFalse(promotion.getMessage().contains("private-storage-path"));
    }

    private static PurchaseRequisitionSubmitForm submitForm(Long id, Integer version) {
        PurchaseRequisitionEntryForm entryForm = new PurchaseRequisitionEntryForm();
        entryForm.setMaterialName("测试物料");
        entryForm.setUnit("件");
        entryForm.setQuantity(BigDecimal.ONE);

        PurchaseRequisitionSubmitForm form = new PurchaseRequisitionSubmitForm();
        form.setId(id);
        form.setVersion(version);
        form.setSubject("测试采购申请");
        form.setBizDate(LocalDate.of(2026, 7, 28));
        form.setEntries(List.of(entryForm));
        return form;
    }
}
