package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillDefinition;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillDraftReceipt;
import sm.domain.sys.development.billdesign.contract.BillField;
import sm.domain.sys.development.billdesign.contract.BillReference;
import sm.domain.sys.development.billdesign.contract.CodeBillOperations;
import sm.domain.sys.development.billdesign.contract.CodeBillPreparation;
import sm.domain.sys.development.billdesign.contract.CodeBillProvider;
import sm.domain.sys.development.billdesign.contract.CodeBillRowReceipt;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CodeBillCatalogTests {
    private static final String KEY = "example.office.request";

    @Test
    void publishedDescriptionUsesSaveRulesAndDoesNotExposeStorageOrLayout() {
        var json = JsonMapper.builder().build();
        var model = json.readValue("""
                {"objectKey":"example.office.request","name":"申请单",
                 "entities":[{"key":"head","tableName":"t_example_request","fields":[
                   {"id":"kind","key":"kind","name":"类型","type":"MULTI_ENUM","rules":{"minCount":1},
                    "options":[{"value":"taxi","label":"出租车"}]},
                   {"id":"owner","key":"owner","name":"经办人","type":"USER","rules":{"submitRequired":true}}]}]}
                """, BillDefinitionForm.class);
        var descriptor = BillDescriptors.published(model, 2);
        assertTrue(descriptor.fields().getFirst().required());
        assertFalse(descriptor.fields().getLast().required());
        var payload = json.writeValueAsString(descriptor);
        assertEquals(descriptor, json.readValue(payload, BillDescriptor.class));
        assertTrue(payload.contains("\"referenceProperties\":[\"id\",\"number\",\"name\"]"));
        assertFalse(payload.contains("t_example_request"));
        assertFalse(payload.contains("layout"));
    }

    @Test
    void onlyExplicitProvidersCanPrepareDrafts() {
        var basic = mock(CodeBillOperations.class);
        doReturn(Request.class).when(basic).type();
        var target = mock(CodeBillPreparation.class);
        doReturn(Order.class).when(target).type();
        var catalog = new CodeBillCatalog(List.of(basic, target));
        assertFalse(catalog.find(KEY).orElseThrow().operations().contains(BillDescriptor.Operation.PREPARE_DRAFT));
        assertTrue(catalog.find("example.office.test-order").orElseThrow().operations().contains(BillDescriptor.Operation.PREPARE_DRAFT));
    }

    @BillDefinition(objectKey = KEY, name = "采购", entries = @BillDefinition.Entry(id = "items", key = "items", name = "采购明细", type = Order.class))
    private record Purchase(@BillField(id = "subject", name = "主题") String subject) {
    }

    @Test
    void receiptSupportRequiresExplicitProviderWhenAnObjectHasEntries() {
        var basic = mock(CodeBillPreparation.class);
        doReturn(Purchase.class).when(basic).type();
        assertFalse(new CodeBillCatalog(List.of(basic)).find(KEY).orElseThrow().supportsPushReceipt());
        var provider = mock(CodeBillRowReceipt.class);
        doReturn(Purchase.class).when(provider).type();
        assertTrue(new CodeBillCatalog(List.of(provider)).find(KEY).orElseThrow().supportsPushReceipt());
        doReturn(Request.class).when(provider).type();
        assertThrows(IllegalArgumentException.class, () -> new CodeBillCatalog(List.of(provider)));
    }

    @Test
    void gatewayRejectsMissingKeysDuplicateIdsAndNonInteractiveCreation() {
        var provider = mock(CodeBillRowReceipt.class);
        doReturn(Purchase.class).when(provider).type();
        var mapper = mock(BillDesignMapper.class);
        when(mapper.codeAvailable(KEY)).thenReturn(true);
        var user = mock(CurrentUserContext.class);
        when(user.getOrgId()).thenReturn(2L);
        var gateway = new DefaultBillObjectGateway(new CodeBillCatalog(List.of(provider)), mapper, user,
                mock(BillRuntimeReader.class), mock(MetadataBillOperations.class), mock(BillObjectCatalogService.class));
        var draft = new BillDraft(2L, LocalDate.now(), Map.of(), Map.of("items", List.of(Map.of(), Map.of())));
        var keys = Map.of("items", List.of("first", "last"));
        var valid = new BillDraftReceipt(3, Map.of("items", Map.of("last", 55L, "first", 56L)));
        when(provider.createDraftWithReceipt(draft, keys)).thenReturn(
                new BillDraftReceipt(3, Map.of("items", Map.of("first", 55L))),
                new BillDraftReceipt(3, Map.of("items", Map.of("first", 55L, "last", 55L))), valid);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThrows(BizException.class, () -> gateway.createDraftWithReceipt(KEY, 1, draft, Map.of("items", List.of("same", "same"))));
            assertThrows(BizException.class, () -> gateway.createDraftWithReceipt(KEY, 1, draft, keys));
            assertThrows(BizException.class, () -> gateway.createDraftWithReceipt(KEY, 1, draft, keys));
            assertEquals(valid, gateway.createDraftWithReceipt(KEY, 1, draft, keys));
            var denied = assertThrows(BizException.class, () -> BillWorkflowIdentity.run(1L, 2L, false,
                    () -> gateway.createDraftWithReceipt(KEY, 1, draft, keys)));
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), denied.getCode());
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }

    @Test
    void onlyRegisteredTypesAndExplicitFieldsBecomeImmutableDescriptions() {
        var catalog = new CodeBillCatalog(List.of(() -> Request.class, () -> Order.class));
        assertTrue(catalog.contains(KEY));
        assertFalse(new CodeBillCatalog(List.of()).contains(KEY));
        assertTrue(catalog.find("example.office.unknown").isEmpty());
        var descriptor = catalog.find(KEY).orElseThrow();
        assertEquals("CODE", descriptor.definitionSource());
        assertEquals(3, descriptor.version());
        assertEquals("申请单", descriptor.name());
        assertThrows(UnsupportedOperationException.class, descriptor.fields()::clear);
        var fields = descriptor.fields().stream().collect(Collectors.toMap(BillDescriptor.Field::key, field -> field));
        assertEquals(Set.of("start", "owner", "reason", "category", "amount"), fields.keySet());
        var category = fields.get("category");
        assertEquals("item", category.id());
        assertEquals("类别", category.name());
        assertEquals("BASIC", category.type());
        assertEquals("BASIC", category.target());
        assertEquals("REQUEST_TYPE", category.category());
        assertEquals("USER", fields.get("owner").target());
        assertEquals(List.of("id", "number", "name"), fields.get("owner").referenceProperties());
        assertTrue(descriptor.operations().isEmpty());
        assertFalse(fields.get("owner").writable());
        assertEquals("DATE", fields.get("start").type());
        assertEquals("TEXT", fields.get("reason").type());
        assertEquals("DECIMAL", fields.get("amount").type());
        assertEquals(Set.of("BOOLEAN", "INTEGER", "ORG"), catalog.find("example.office.test-order").orElseThrow()
                .fields().stream().map(BillDescriptor.Field::type).collect(Collectors.toSet()));
    }

    @Test
    void duplicatedObjectIdentityFailsRegistrationAndCannotBeInstalledByDesigner() {
        CodeBillProvider provider = () -> Request.class;
        assertThrows(IllegalArgumentException.class, () -> new CodeBillCatalog(List.of(provider, provider)));
        var catalog = new CodeBillCatalog(List.of(provider));
        catalog.requireAvailable("example.office.available");
        var conflict = assertThrows(BizException.class, () -> catalog.requireAvailable(KEY));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), conflict.getCode());
    }

    @Test
    void malformedOrAmbiguousDeclarationsFailAtAssembly() {
        for (Class<?> type : List.of(Unregistered.class, MissingField.class, DuplicateKey.class, DuplicateId.class,
                Unsupported.class, BadCategory.class, BadReference.class, ConflictingEntry.class, BadChoice.class, BadPrecision.class)) {
            assertThrows(IllegalArgumentException.class, () -> new CodeBillCatalog(List.of(() -> type)), type.getName());
        }
    }

    private static class Unregistered {
        @BillField(id = "audit", name = "审计信息")
        private String audit;
    }

    @BillDefinition(objectKey = KEY, name = "申请单", version = 3)
    private static class Request extends Unregistered {
        @BillField(id = "why", name = "事由", key = "reason")
        private String subject;
        @BillField(id = "person", name = "申请人")
        @BillReference(type = BillReference.Kind.USER)
        private Long owner;
        @BillField(id = "item", name = "类别")
        @BillReference(type = BillReference.Kind.BASIC, category = "REQUEST_TYPE")
        private long category;
        @BillField(id = "money", name = "金额")
        private BigDecimal amount;
        @BillField(id = "begin", name = "开始日期")
        private LocalDate start;
        private String privateValue;

        Request() {
            throw new AssertionError("元数据装配不应创建业务对象");
        }
    }

    @BillDefinition(objectKey = "example.office.test-order", name = "测试订单")
    private record Order(@BillField(id = "enabled", name = "启用") boolean enabled,
            @BillField(id = "quantity", name = "数量") int quantity,
            @BillField(id = "company", name = "组织") @BillReference(type = BillReference.Kind.ORG) Long company) {
    }

    @BillDefinition(objectKey = KEY, name = "缺失字段描述")
    private record MissingField(@BillReference(type = BillReference.Kind.USER) Long owner) {
    }

    @BillDefinition(objectKey = KEY, name = "重复编码")
    private record DuplicateKey(@BillField(id = "from", name = "起点") String start, @BillField(id = "to", name = "终点", key = "start") String end) {
    }

    @BillDefinition(objectKey = KEY, name = "重复标识")
    private record DuplicateId(@BillField(id = "place", name = "起点") String start, @BillField(id = "place", name = "终点") String end) {
    }

    @BillDefinition(objectKey = KEY, name = "不支持的类型")
    private record Unsupported(@BillField(id = "items", name = "明细") List<String> items) {
    }

    @BillDefinition(objectKey = KEY, name = "未指定分类")
    private record BadCategory(@BillField(id = "category", name = "类别") @BillReference(type = BillReference.Kind.BASIC) Long category) {
    }

    @BillDefinition(objectKey = KEY, name = "引用类型不符")
    private record BadReference(@BillField(id = "owner", name = "申请人") @BillReference(type = BillReference.Kind.USER) String owner) {
    }

    @BillDefinition(objectKey = KEY, name = "分录与单头字段重用标识", entries = @BillDefinition.Entry(id = "items", key = "items", name = "商品", type = Order.class))
    private record ConflictingEntry(@BillField(id = "quantity", name = "总数量") int total) {
    }

    @BillDefinition(objectKey = KEY, name = "枚举项不匹配")
    private record BadChoice(@BillField(id = "kind", name = "分类", options = {
            "A", "B"}, optionLabels = {"国内"}) String kind){
    }

    @BillDefinition(objectKey = KEY, name = "小数位超过精度")
    private record BadPrecision(@BillField(id = "days", name = "天数", precision = 2, scale = 3) BigDecimal days) {
    }
}
