package sm.domain.sys.base.billdesign.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.billdesign.contract.BillDefinition;
import sm.domain.sys.base.billdesign.contract.BillDescriptor;
import sm.domain.sys.base.billdesign.contract.BillField;
import sm.domain.sys.base.billdesign.contract.BillReference;
import sm.domain.sys.base.billdesign.contract.CodeBillProvider;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeBillCatalogTests {
    private static final String KEY = "example.office.request";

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
        assertEquals(new BillDescriptor.Field("item", "category", "类别", "BASIC", "REQUEST_TYPE"), fields.get("category"));
        assertEquals(new BillDescriptor.Field("person", "owner", "申请人", "USER", null), fields.get("owner"));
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
        for (Class<?> type : List.of(Unregistered.class, MissingField.class, DuplicateKey.class, DuplicateId.class, Unsupported.class, BadCategory.class, BadReference.class)) {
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
}
