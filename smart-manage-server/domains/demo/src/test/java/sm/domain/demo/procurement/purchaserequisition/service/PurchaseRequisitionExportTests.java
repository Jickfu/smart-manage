package sm.domain.demo.procurement.purchaserequisition.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.Validation;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import sm.domain.demo.common.BillSnapshotReader;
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
import sm.system.datascope.DataScope;
import sm.system.datascope.DataScopeResolver;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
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
    private final DataScopeResolver scopes = mock(DataScopeResolver.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final PurchaseRequisitionService service = new PurchaseRequisitionService(mock(CurrentUserContext.class),
            bills, entries, mock(PurchaseRequisitionTxService.class), mock(PurchaseRequisitionConverter.class),
            mock(AttachmentGateway.class), new PurchaseRequisitionDataScope(scopes), excel, artifacts, organizations, users,
            new BillSnapshotReader(transactions));
    private final OrgReference archived = new OrgReference(10L, null, "HQ", "总部", null, null, "COMPANY", false, true);

    @BeforeEach
    void setUp() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "purchase-query");
        TableInfoHelper.initTableInfo(assistant, PurchaseRequisitionEntity.class);
        TableInfoHelper.initTableInfo(assistant, PurchaseRequisitionEntryEntity.class);
        when(scopes.resolve(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, "VIEW"))
                .thenReturn(new DataScope(true, true, Set.of(), 20L));
    }

    @Test
    void emptyViewScopeDeniesListSelectedExportAndRecentRecords() {
        var denied = new DataScope(false, false, Set.of(), 20L);
        when(scopes.resolve(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, "VIEW")).thenReturn(denied);
        var form = new PurchaseRequisitionExportForm();
        form.setIds(List.of(-1L));
        form.setLayout(DataExportLayout.EXPORT_TEMPLATE);
        when(bills.selectPage(any(), any())).thenAnswer(invocation -> invocation.<Page<PurchaseRequisitionEntity>>getArgument(0));
        service.listPage(form);
        service.export(form);
        service.homeSummary();
        ArgumentCaptor<LambdaQueryWrapper<PurchaseRequisitionEntity>> queries = ArgumentCaptor.captor();
        verify(bills).selectPage(any(), queries.capture());
        verify(bills, times(2)).selectList(queries.capture());
        verify(bills).selectStatusCounts(denied);
        assertThat(queries.getAllValues()).hasSize(3).allSatisfy(query -> assertThat(query.getSqlSegment()).contains("1 = 0"));
        verifyNoInteractions(entries);
    }

    @Test
    void statusCountsAndRecentRecordsShareOneReadOnlySnapshot() {
        service.homeSummary();

        var order = inOrder(transactions, bills);
        var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        order.verify(transactions).getTransaction(definition.capture());
        assertThat(definition.getValue().isReadOnly()).isTrue();
        assertThat(definition.getValue().getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        order.verify(bills).selectStatusCounts(any());
        order.verify(bills).selectList(any());
        order.verify(transactions).commit(any());
        verifyNoMoreInteractions(transactions);
    }

    @Test
    void limitsSelectedIdsBeforeBuildingTheSqlQuery() {
        var form = new PurchaseRequisitionExportForm();
        form.setLayout(DataExportLayout.EXPORT_TEMPLATE);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            form.setIds(java.util.Collections.nCopies(10_000, 1L));
            assertThat(validator.validate(form)).isEmpty();
            form.setIds(java.util.Collections.nCopies(10_001, 1L));
            assertThat(validator.validate(form)).isNotEmpty();
            form.setIds(java.util.Collections.singletonList(null));
            assertThat(validator.validate(form)).isNotEmpty();
        }
    }

    @Test
    void listAndFilteredExportTreatSearchMetacharactersAsLiteralText() {
        var form = new PurchaseRequisitionExportForm();
        form.setKeyword(" PR_10%\\ ");
        form.setLayout(DataExportLayout.EXPORT_TEMPLATE);
        when(bills.selectPage(any(), any())).thenAnswer(invocation -> invocation.<Page<PurchaseRequisitionEntity>>getArgument(0));
        when(bills.selectList(any())).thenReturn(List.of());

        service.listPage(form);
        service.export(form);

        ArgumentCaptor<LambdaQueryWrapper<PurchaseRequisitionEntity>> queries = ArgumentCaptor.captor();
        verify(bills).selectPage(any(), queries.capture());
        verify(bills).selectList(queries.capture());
        assertThat(queries.getAllValues()).hasSize(2).allSatisfy(query -> {
            assertThat(query.getSqlSegment()).contains("number LIKE", "subject LIKE");
            assertThat(query.getParamNameValuePairs().values()).containsExactly("%PR\\_10\\%\\\\%", "%PR\\_10\\%\\\\%");
        });
        assertThat(form.getKeyword()).isEqualTo(" PR_10%\\ ");
    }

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

        ArgumentCaptor<LambdaQueryWrapper<PurchaseRequisitionEntryEntity>> entryQuery = ArgumentCaptor.captor();
        verify(entries).selectList(entryQuery.capture());
        assertThat(entryQuery.getValue().getSqlSegment()).contains("ORDER BY parent_id ASC,sort ASC,id ASC");
        verify(organizations).findByIds(List.of(10L));
        verify(users).findByIds(List.of(20L));
        verifyNoMoreInteractions(organizations, users);
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(artifacts).create(any(), any(), any(), bytes.capture(), any(), any());
        var rows = excel.read(bytes.getValue());
        boolean importing = layout == DataExportLayout.IMPORT_TEMPLATE;
        assertThat(rows).extracting(row -> row.values().get(importing ? "采购明细.物料名称" : "物料")).containsExactly("纸张", "纸张", "纸张", "");
        assertThat(rows).extracting(row -> row.values().get(importing ? "采购明细.数量" : "数量"))
                .containsExactly("9999999999999.999999", "0.000001", "15.230000", "");
        if (importing) {
            assertThat(rows).extracting(row -> row.values().get("分组标识")).containsExactly("1", "1", "1", "2");
            assertThat(rows).allSatisfy(row -> assertThat(row.values()).containsEntry("主题", "+精密物料").containsEntry("业务日期", "2030-04-01").doesNotContainKeys("所属组织编码", "申请人工号"));
        } else {
            assertThat(rows).extracting(row -> row.values().get("编码")).containsExactly("PR1", "PR1", "PR1", "PR2");
            assertThat(rows).allSatisfy(row -> assertThat(row.values()).containsEntry("所属组织编码", "HQ").containsEntry("申请人工号", "U20"));
        }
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
        bill.setSubject("+精密物料");
        bill.setBizDate(java.time.LocalDate.of(2030, 4, 1));
        bill.setOrgId(10L);
        bill.setApplicantId(20L);
        return bill;
    }
}
