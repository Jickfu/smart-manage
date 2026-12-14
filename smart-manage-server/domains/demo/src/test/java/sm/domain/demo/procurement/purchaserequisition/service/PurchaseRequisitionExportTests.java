package sm.domain.demo.procurement.purchaserequisition.service;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import sm.domain.demo.procurement.purchaserequisition.converter.PurchaseRequisitionConverter;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionExportForm;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class PurchaseRequisitionExportTests {
    private final PurchaseRequisitionMapper bills = mock(PurchaseRequisitionMapper.class);
    private final PurchaseRequisitionEntryMapper entries = mock(PurchaseRequisitionEntryMapper.class);
    private final OrgReferenceReader organizations = mock(OrgReferenceReader.class);
    private final UserReferenceReader users = mock(UserReferenceReader.class);
    private final FileArtifactGateway artifacts = mock(FileArtifactGateway.class);
    private final ExcelWorkbookService excel = new ExcelWorkbookService();
    private final PurchaseRequisitionService service = new PurchaseRequisitionService(mock(CurrentUserContext.class),
            bills, entries, mock(PurchaseRequisitionTxService.class), mock(PurchaseRequisitionConverter.class),
            mock(AttachmentGateway.class), mock(PurchaseRequisitionDataScope.class), excel, artifacts, organizations, users);
    private final OrgReference archived = new OrgReference(10L, null, "HQ", "总部", null, null, "COMPANY", false, true);

    @ParameterizedTest
    @EnumSource(DataExportLayout.class)
    void bothLayoutsLoadHistoricalReferencesOnceAndKeepBillsWithoutEntries(DataExportLayout layout) {
        when(bills.selectList(any())).thenReturn(List.of(bill(1L), bill(2L)));
        var quantities = List.of("9999999999999.999999", "0.000001", "15.230000");
        when(entries.selectList(any())).thenReturn(quantities.stream().map(quantity -> {
            var entry = new PurchaseRequisitionEntryEntity();
            entry.setParentId(1L);
            entry.setMaterialName("纸张");
            entry.setQuantity(new java.math.BigDecimal(quantity));
            return entry;
        }).toList());
        when(organizations.findByIds(List.of(10L))).thenReturn(Map.of(10L, archived));
        when(users.findByIds(List.of(20L))).thenReturn(Map.of(20L, new UserReference(20L, "U20", "张三", null, null, false)));
        var form = new PurchaseRequisitionExportForm();
        form.setLayout(layout);
        service.export(form);

        verify(organizations).findByIds(List.of(10L));
        verify(users).findByIds(List.of(20L));
        verifyNoMoreInteractions(organizations, users);
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(artifacts).create(any(), any(), any(), bytes.capture(), any(), any());
        var rows = excel.read(bytes.getValue());
        String required = layout == DataExportLayout.IMPORT_TEMPLATE ? "*" : "";
        assertThat(rows).extracting(row -> row.values().get("编码")).containsExactly("PR1", "PR1", "PR1", "PR2");
        assertThat(rows).extracting(row -> row.values().get("物料" + required)).containsExactly("纸张", "纸张", "纸张", "");
        assertThat(rows).extracting(row -> row.values().get("数量" + required))
                .containsExactly("9999999999999.999999", "0.000001", "15.230000", "");
        assertThat(rows).allSatisfy(row -> assertThat(row.values())
                .containsEntry("所属组织编码" + required, "HQ").containsEntry("申请人工号" + required, "U20"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"组织不存在", "用户不存在"})
    void missingReferencesStillStopExport(String expected) {
        when(bills.selectList(any())).thenReturn(List.of(bill(1L)));
        if (expected.equals("用户不存在")) {
            when(organizations.findByIds(any())).thenReturn(Map.of(10L, archived));
        }
        var form = new PurchaseRequisitionExportForm();
        form.setLayout(DataExportLayout.EXPORT_TEMPLATE);
        var failure = assertThrows(BizException.class, () -> service.export(form));
        assertThat(failure.getCode()).isEqualTo(ResultEnum.NOT_FOUND.getCode());
        assertThat(failure).hasMessageContaining(expected);
        verifyNoInteractions(artifacts);
    }

    private PurchaseRequisitionEntity bill(long id) {
        var bill = new PurchaseRequisitionEntity();
        bill.setId(id);
        bill.setNumber("PR" + id);
        bill.setOrgId(10L);
        bill.setApplicantId(20L);
        return bill;
    }
}
