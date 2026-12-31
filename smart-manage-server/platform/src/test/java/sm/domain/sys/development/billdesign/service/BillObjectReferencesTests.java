package sm.domain.sys.development.billdesign.service;

import java.util.List;

import cn.dev33.satoken.exception.NotPermissionException;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.development.billdesign.contract.BillDefinition;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillField;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.contract.CodeBillOperations;
import sm.domain.sys.development.billdesign.contract.CodeBillReferences;
import sm.domain.sys.development.billdesign.contract.CodeMasterDataProvider;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class BillObjectReferencesTests {
    private static final String KEY = "verify.office.request";
    private static final BillObjectRef REF = new BillObjectRef(KEY, 2, "subject", List.of());
    private static final BillReferenceQuery QUERY = new BillReferenceQuery(1, 10, "", null, null, null, null);

    @BillDefinition(objectKey = KEY, name = "申请单", version = 2)
    private record Request(@BillField(id = "subject", name = "标题") String title) {
    }

    @BillDefinition(objectKey = "verify.office.city", name = "差旅城市", version = 3)
    private record City(@BillField(id = "title", name = "名称") String name, @BillField(id = "region", name = "地区") String region, String secret) {
    }

    @Test
    void codeMasterDataOnlyProvidesDeclaredReferenceFieldsAndNeverNeedsDraftOperations() {
        var provider = mock(CodeMasterDataProvider.class);
        doReturn(City.class).when(provider).type();
        when(provider.scope()).thenReturn(CodeMasterDataProvider.Scope.ORGANIZATION);
        var catalog = new CodeBillCatalog(List.of(provider));
        var key = "verify.office.city";
        var descriptor = catalog.find(key).orElseThrow();
        assertEquals("MASTER_DATA", descriptor.objectKind());
        assertEquals(List.of("region"), descriptor.masterData().lookupFields());
        assertEquals(List.of(BillDescriptor.Operation.REFERENCE), descriptor.operations());
        assertThrows(BizException.class, () -> catalog.operations(key));
        var mapper = mock(BillDesignMapper.class);
        when(mapper.codeAvailable(key)).thenReturn(true);
        var references = new BillObjectReferences(catalog, mapper, null, null, null);
        var ref = new BillObjectRef(key, 3, null, List.of());
        var page = new BillReferencePage(0, List.of());
        try (var transaction = mockStatic(TransactionSynchronizationManager.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            when(provider.references(ref, QUERY, BillReferenceQuery.Purpose.HISTORY)).thenReturn(page);
            assertEquals(page, references.page(ref, QUERY, null, null, BillReferenceQuery.Purpose.HISTORY));
            assertThrows(BizException.class, () -> references.page(new BillObjectRef(key, 2, null, List.of()), QUERY));
            var invalid = new BillObjectRef(key, 3, null, List.of(new BillObjectRef.Property("field:secret", "内部备注", "TEXT")));
            assertThrows(BizException.class, () -> references.page(invalid, QUERY));
        }
    }

    @Test
    void codeReferencesRequireAnAvailableTargetAndTheExactDeclaredVersion() {
        var provider = mock(CodeBillReferences.class);
        doReturn(Request.class).when(provider).type();
        var mapper = mock(BillDesignMapper.class);
        var references = new BillObjectReferences(new CodeBillCatalog(List.of(provider)), mapper, null, null, null);
        assertThrows(IllegalStateException.class, () -> references.page(REF, QUERY));
        try (var transaction = mockStatic(TransactionSynchronizationManager.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> references.page(REF, QUERY)).getCode());
            when(mapper.codeAvailable(KEY)).thenReturn(true);
            var withdrawn = mock(CodeBillOperations.class);
            doReturn(Request.class).when(withdrawn).type();
            var disabled = new BillObjectReferences(new CodeBillCatalog(List.of(withdrawn)), mapper, null, null, null);
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> disabled.page(REF, QUERY)).getCode());
            var stale = new BillObjectRef(KEY, 1, "subject", List.of());
            assertThrows(BizException.class, () -> references.page(stale, QUERY));
            var privateFilter = new BillReferenceQuery(1, 10, "", null, "field:subject", "EQ", "未公开的过滤属性");
            assertThrows(BizException.class, () -> references.page(REF, privateFilter));
            var page = new BillReferencePage(0, List.of());
            when(provider.references(REF, QUERY)).thenReturn(page).thenThrow(NotPermissionException.class);
            assertEquals(page, references.page(REF, QUERY));
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> references.page(REF, QUERY)).getCode());
        }
    }
}
