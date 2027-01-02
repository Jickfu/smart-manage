package sm.domain.sys.development.billconversion.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery.Item;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery.Resource;
import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.domain.sys.development.billconversion.mapper.BillConversionMapper;
import sm.domain.sys.development.billconversion.model.entity.BillConversionEntity;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.formula.service.DefaultFormulaCatalog;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ConversionDeliveryTests {
    private static final Item ITEM = new Item("createExpense", "生成报销", "demo.office.travel", "demo.office.expense", 8, 3, 4, false, null);
    private static final String RULE = """
            {"schemaVersion":1,"source":{"objectKey":"demo.office.travel","version":8},"target":{"objectKey":"demo.office.expense","version":3},
             "bizDate":{"kind":"HEADER","key":"bizDate"},"entries":[],"plugins":[],
             "mappings":[{"target":{"scope":"head","fieldId":"cost"},"onNull":"ERROR","value":{"kind":"LITERAL","literal":"12345"}}]}
            """;
    private final BillConversionMapper mapper = mock(BillConversionMapper.class);
    private final BillObjectGateway gateway = mock(BillObjectGateway.class);
    private final ConversionCompiler compiler = new ConversionCompiler(new DefaultFormulaCatalog());
    private final ConversionPlanning planning = new ConversionPlanning(compiler, new ConversionPlugins(List.of()), gateway);
    private final JsonMapper json = JsonMapper.builder().build();
    private final ConversionWriter writer = new ConversionWriter(mapper, mock(CurrentUserContext.class), json, compiler, planning);
    private final ConversionDelivery delivery = new ConversionDeliveryService(mapper, writer, planning, json);

    @Test
    void readsCandidatesWithoutLocalObjectAccessAndKeepsNumericTextLiterals() {
        var plan = delivery.plan(new Resource(ITEM, RULE), candidates(false));
        var local = json.readValue(plan.definition(), ConversionRuleForm.class);
        assertThat(local.source().version()).isEqualTo(1);
        assertThat(local.target().version()).isEqualTo(5);
        assertThat(local.mappings().getFirst().value().literal()).isEqualTo("12345");
        assertThat(plan.dependencies()).anyMatch(line -> line.contains("禁止重复"));
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void externalCodeEndpointMustMatchProviderVersionOperationsAndRowSupport(boolean sourceCode) {
        String key = sourceCode ? ITEM.sourceKey() : ITEM.targetKey();
        var object = candidates(false).get(key);
        var packaged = candidates(false).get(sourceCode ? ITEM.targetKey() : ITEM.sourceKey());
        var selected = Map.of(packaged.objectKey(), packaged);
        int version = sourceCode ? ITEM.sourceVersion() : ITEM.targetVersion();
        var current = new BillDescriptor(key, object.name(), version, "CODE", object.fields(), List.of(), object.operations());
        when(gateway.describeCodeBill(key)).thenReturn(current);
        var item = new Item(ITEM.number(), ITEM.name(), ITEM.sourceKey(), ITEM.targetKey(), 8, 3, 4, false, key);
        String signature = sourceCode ? "CODE:HEAD:QUERY,READ" : "CODE:HEAD:CREATE_DRAFT,PREPARE_DRAFT";
        var resource = new Resource(item, RULE, Map.of(key, signature));
        var plan = delivery.plan(resource, selected);
        assertThat(plan.dependencies()).anyMatch(line -> line.contains("包外代码单据 " + key));
        assertThrows(BizException.class, () -> delivery.plan(resource, candidates(false)));
        assertThrows(BizException.class, () -> delivery.plan(new Resource(item, RULE, Map.of(key, signature + ",ROW_RECEIPT")), selected));
        when(gateway.describeCodeBill(key)).thenReturn(new BillDescriptor(key, object.name(), version + 1, "CODE", object.fields(), List.of(), object.operations()));
        assertThat(assertThrows(BizException.class, () -> delivery.plan(resource, selected)).getMsg()).contains("版本不匹配");
    }

    @Test
    void deliveryPreservesQuantityFieldsAndRevalidatesThemAgainstLocalVersions() {
        var amount = new Field("amount", "qty", "数量", "DECIMAL", null, null, List.of(), true, true, null, 18, 6, null);
        var source = new BillDescriptor(ITEM.sourceKey(), "申请", 1, "METADATA", List.of(),
                List.of(new BillDescriptor.Entry("lines", "lines", "申请明细", List.of(amount))), List.of(Operation.QUERY, Operation.READ));
        var target = new BillDescriptor(ITEM.targetKey(), "到货", 5, "METADATA", List.of(),
                List.of(new BillDescriptor.Entry("items", "items", "到货明细", List.of(amount))), List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT));
        String definition = """
                {"schemaVersion":1,"source":{"objectKey":"demo.office.travel","version":8},"target":{"objectKey":"demo.office.expense","version":3},
                "bizDate":{"kind":"HEADER","key":"bizDate"},"plugins":[],"allowRepeat":true,
                "entries":[{"targetEntryId":"items","mode":"EACH","sourceEntryId":"lines","sourceQuantityFieldId":"amount","targetQuantityFieldId":"amount"}],
                "mappings":[{"target":{"scope":"items","fieldId":"amount"},"onNull":"ERROR","value":{"kind":"FIELD","scope":"lines","fieldId":"amount"}}]}
                """;
        var objects = Map.of(ITEM.sourceKey(), source, ITEM.targetKey(), target);
        var plan = delivery.plan(new Resource(ITEM, definition), objects);
        var rebound = json.readValue(plan.definition(), ConversionRuleForm.class);
        assertThat(rebound.entries()).containsExactly(new ConversionRuleForm.Entry("items", "EACH", "lines", null, "amount", "amount"));
        assertThat(plan.dependencies()).contains("分次下推 lines.amount → items.amount");
        var removed = definition.replace("\"sourceQuantityFieldId\":\"amount\"", "\"sourceQuantityFieldId\":\"removed\"");
        assertThrows(BizException.class, () -> delivery.plan(new Resource(ITEM, removed), objects));
        var legacy = new ConversionRuleForm.Entry("items", "EACH", "lines", null);
        assertThat(json.writeValueAsString(legacy)).doesNotContain("Quantity");
        verifyNoInteractions(gateway);
    }

    @Test
    void keepsPublishedDefinitionWhenOnlyPluginBindingOrderDiffers() {
        var plugin = mock(ConversionPlugin.class);
        when(plugin.definition()).thenReturn(new ConversionPlugin.Definition("compare.v1", "比较", ConversionPlugin.Stage.AFTER,
                Map.of("left", "TEXT", "right", "TEXT"), Set.of(), true));
        var withPlugin = new ConversionPlanning(compiler, new ConversionPlugins(List.of(plugin)), gateway);
        var pluginWriter = new ConversionWriter(mapper, mock(CurrentUserContext.class), json, compiler, withPlugin);
        var service = new ConversionDeliveryService(mapper, pluginWriter, withPlugin, json);
        String incoming = RULE.replace("\"plugins\":[]", """
                "plugins":[{"key":"compare.v1","enabled":true,"bindings":{"left":"cost","right":"cost"}}]
                """);
        String previous = incoming.replace("\"version\":8", "\"version\":1").replace("\"version\":3", "\"version\":5")
                .replace("\"left\":\"cost\",\"right\":\"cost\"", "\"right\":\"cost\",\"left\":\"cost\"");
        var objects = candidates(false);
        var rule = json.readValue(previous, ConversionRuleForm.class);
        var snapshot = new ConversionSnapshot(rule, objects.get(ITEM.sourceKey()), objects.get(ITEM.targetKey()));
        when(mapper.publication(ITEM.number())).thenReturn(new BillConversionMapper.Publication(ITEM.number(), ITEM.name(), ITEM.sourceKey(),
                ITEM.targetKey(), 1, false, json.writeValueAsString(snapshot)));

        var plan = service.plan(new Resource(ITEM, incoming), objects);
        assertThat(plan.changed()).isFalse();
        assertThat(plan.previous()).isEqualTo(json.writeValueAsString(rule));
        assertThat(plan.definition()).isEqualTo(plan.previous());
        verify(mapper).publication(ITEM.number());
    }

    @ParameterizedTest
    @CsvSource({"COUNT,计数", "SUM,合计（costs.cost）", "FIRST,首行（costs.cost）"})
    void describesAggregationsIncludingCountsWithoutAnExpression(String mode, String label) {
        var field = new Field("cost", "cost", "费用", "INTEGER", null, null, List.of(), true, false, null, null, null, null);
        var entry = new BillDescriptor.Entry("costs", "costs", "费用明细", List.of(field));
        var source = new BillDescriptor(ITEM.sourceKey(), "出差", 1, "METADATA", List.of(), List.of(entry), List.of(Operation.QUERY, Operation.READ));
        var target = new BillDescriptor(ITEM.targetKey(), "报销", 5, "METADATA", List.of(field), List.of(), List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT));
        var value = "COUNT".equals(mode) ? "null" : """
                {"kind":"FIELD","scope":"costs","fieldId":"cost"}
                """;
        var mapping = """
                "aggregate":{"sourceEntryId":"costs","mode":"%s","skipNull":false},"value":%s
                """.formatted(mode, value);
        var resource = new Resource(ITEM, RULE.replace("\"value\":{\"kind\":\"LITERAL\",\"literal\":\"12345\"}", mapping));
        var plan = delivery.plan(resource, Map.of(source.objectKey(), source, target.objectKey(), target));
        assertThat(plan.dependencies()).contains("head.cost ← costs " + label);
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsMultiReferenceIdsInConditionsAndFallbackWithoutConsultingLocalData(boolean fallback) {
        String reference = "{\"kind\":\"LITERAL\",\"literal\":[\"12345\"]}";
        String empty = "{\"kind\":\"NULL\"}";
        String conditional = """
                {"kind":"CONDITION","branches":[{"condition":{"logic":"ALL","conditions":[{"left":{"kind":"HEADER","key":"number"},"operator":"EQ","right":"单号"}]},
                  "value":%s}],"otherwise":%s}
                """.formatted(fallback ? empty : reference, fallback ? reference : empty);
        var resource = new Resource(ITEM, RULE.replace("{\"kind\":\"LITERAL\",\"literal\":\"12345\"}", conditional));
        assertThat(assertThrows(BizException.class, () -> delivery.plan(resource, candidates(true))).getMsg())
                .contains("head.cost", fallback ? "其余情况" : "条件分支 1").doesNotContain("12345");
        verifyNoInteractions(gateway, mapper);
    }

    @Test
    void refusesUnknownFieldsMismatchedVersionsAndMissingEndpoints() {
        for (var bad : List.of(RULE.replace("\"version\":8", "\"version\":9"), RULE.replace("\"plugins\":[]", "\"unknown\":true,\"plugins\":[]"), RULE + "{}")) {
            assertThrows(BizException.class, () -> delivery.plan(new Resource(ITEM, bad), candidates(false)));
        }
        assertThrows(BizException.class, () -> delivery.plan(new Resource(ITEM, RULE), Map.of()));
        verifyNoInteractions(gateway, mapper);
    }

    @Test
    void installationDoesNotCreateItsOwnTransaction() {
        assertThrows(IllegalStateException.class, () -> delivery.lock(Set.of(ITEM.number())));
        assertThrows(IllegalStateException.class, () -> delivery.install(new Resource(ITEM, RULE), null));
        verifyNoInteractions(gateway, mapper);
    }

    @Test
    void restoresOriginalPublicationWhenLegacySnapshotOmitsOptionalDefaults() {
        var objects = candidates(false);
        var source = objects.get(ITEM.sourceKey());
        var target = objects.get(ITEM.targetKey());
        var rule = json.readValue(RULE.replace("\"version\":8", "\"version\":1").replace("\"version\":3", "\"version\":5"), ConversionRuleForm.class);
        var original = new ConversionSnapshot(rule, source, target);
        var legacy = json.writeValueAsString(original).replace("\"allowRepeat\":false,", "");
        assertThat(legacy).isNotEqualTo(json.writeValueAsString(original));
        var entity = new BillConversionEntity();
        entity.setId(100L);
        entity.setVersion(5);
        entity.setPublishedVersion(2);
        entity.setNumber(ITEM.number());
        entity.setName("现场改名");
        entity.setSourceKey(ITEM.sourceKey());
        entity.setTargetKey(ITEM.targetKey());
        when(gateway.lockDefinition(ITEM.sourceKey(), 1)).thenReturn(source);
        when(gateway.lockTargetDefinition(ITEM.sourceKey(), ITEM.targetKey(), 5)).thenReturn(target);
        when(mapper.lock(100L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);
        when(mapper.publication(ITEM.number())).thenReturn(new BillConversionMapper.Publication(ITEM.number(), ITEM.name(), ITEM.sourceKey(), ITEM.targetKey(), 2, true, legacy));
        var saved = writer.save(new ConversionSaveForm(100L, 5, ITEM.number(), ITEM.name(), rule));
        assertThat(saved.getChanged()).isFalse();
        assertThat(saved.getDraft()).isEqualTo(legacy);
        assertThat(saved.getPublishedVersion()).isEqualTo(2);
        var renamed = writer.save(new ConversionSaveForm(100L, 5, ITEM.number(), "其他名称", rule));
        assertThat(renamed.getChanged()).isTrue();
    }

    private static Map<String, BillDescriptor> candidates(boolean reference) {
        var field = new Field("cost", "cost", "费用项目", reference ? "MULTI_REFERENCE" : "TEXT", reference ? "item" : null, reference ? "BASIC" : null,
                List.of(), true, false, null, null, null, null);
        return Map.of(ITEM.sourceKey(), new BillDescriptor(ITEM.sourceKey(), "出差", 1, "METADATA", List.of(), List.of(), List.of(Operation.QUERY, Operation.READ)),
                ITEM.targetKey(), new BillDescriptor(ITEM.targetKey(), "报销", 5, "METADATA", List.of(field), List.of(), List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT)));
    }
}
