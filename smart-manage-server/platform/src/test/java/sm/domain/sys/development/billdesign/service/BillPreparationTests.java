package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillConstantQuery;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillMutation;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.formula.service.DefaultFormulaCatalog;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BillPreparationTests {
    private static final String DEFINITION = """
            {"objectKey":"example.office.request","name":"申请单","operations":["save"],
             "entities":[{"key":"head","fields":[
               {"id":"note","key":"note","name":"事由","type":"TEXT","required":true,"rules":{"defaultValue":" 申请 "}},
               {"id":"sum","key":"total","name":"合计","type":"INTEGER","rules":{"sumFieldId":"amount"}}]},
               {"id":"detail","key":"rows","fields":[
               {"id":"amount","key":"amount","name":"数量","type":"INTEGER","rules":{"defaultValue":"2"}},
               {"id":"item","key":"item","name":"项目","type":"BASIC","category":"ITEM",
                "rules":{"filter":{"attribute":"number","operator":"EQ","fieldId":"amount"}}}]}],
             "plugins":[
               {"id":"first","key":"prepare","event":"save.beforeWrite","enabled":true,"bindings":{"text":"note"}},
               {"id":"second","key":"next","event":"save.beforeWrite","enabled":true,"bindings":{"text":"note"}},
               {"id":"check","key":"check","event":"save.validate","enabled":true,"bindings":{"text":"note"}},
               {"id":"post","key":"post","event":"save.afterWrite","enabled":true,"bindings":{"text":"note"}}]}
            """;
    private static final BillDefinitionForm MODEL = JsonMapper.builder().build().readValue(DEFINITION, BillDefinitionForm.class);
    private static final BillRuntimeReader.Access ACCESS = new BillRuntimeReader.Access(MODEL, 1, 7L, 11L, List.of("save"), BillFieldAccess.UNRESTRICTED);
    private static final BillDraft DRAFT = new BillDraft(11L, LocalDate.of(2026, 1, 1), Map.of(), Map.of("rows", List.of(Map.of(), Map.of("amount", "5"))));
    private final BillTableStore tables = mock(BillTableStore.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final List<String> calls = new ArrayList<>();
    private final BillMutationListener listener = mock(BillMutationListener.class);

    @Test
    void distinguishesUnconfiguredFixedDefaultsFromFalseZeroAndComputedValues() {
        var model = JsonMapper.builder().build().readValue("""
                {"objectKey":"example.office.defaults","name":"默认值","operations":["save"],"plugins":[],
                 "entities":[{"key":"head","fields":[
                   {"id":"note","key":"note","type":"TEXT","required":true,"rules":{"defaultSource":"FIXED"}},
                   {"id":"blank","key":"blank","type":"TEXT","rules":{"defaultValue":" "}},
                   {"id":"flag","key":"flag","type":"BOOLEAN","rules":{"defaultSource":"FIXED","defaultValue":false}},
                   {"id":"count","key":"count","type":"INTEGER","rules":{"defaultValue":"0"}},
                   {"id":"day","key":"day","type":"DATE","rules":{"defaultSource":"BIZ_DATE"}}]}]}
                """, BillDefinitionForm.class);
        assertThat(BillDescriptors.published(model, 1).fields()).extracting(field -> field.defaulted())
                .containsExactly(false, false, true, true, true);
    }

    @Test
    void recomputesDerivedValueAfterTrustedPluginWithoutReapplyingReadOnlyInputChecks() {
        var model = JsonMapper.builder().build().readValue("""
                {"objectKey":"example.office.request","name":"申请单","operations":["save"],
                 "entities":[{"key":"head","fields":[
                    {"id":"note","key":"note","name":"事由","type":"TEXT","rules":{"defaultValue":" 申请 ","readOnly":true}},
                    {"id":"copy","key":"copy","name":"摘要","type":"TEXT"}]}],
                 "rules":[{"id":"copyNote","name":"生成摘要","enabled":true,"targetId":"copy","action":"ASSIGN","match":"ALL","conditions":[],
                    "whenTrue":{"kind":"FIELD","fieldId":"note"}}],
                 "plugins":[{"id":"first","key":"prepare","event":"save.beforeWrite","enabled":true,"bindings":{"text":"note"}}]}
                """, BillDefinitionForm.class);
        var access = new BillRuntimeReader.Access(model, 1, 7L, 11L, List.of("save"), BillFieldAccess.UNRESTRICTED);
        var operations = operations(true, true);
        var draft = new BillDraft(11L, DRAFT.bizDate(), Map.of(), Map.of());
        assertThat(operations.prepareDraft(access, draft).head().values()).containsEntry("note", "申请").containsEntry("copy", "申请");
        var edited = new BillDraft(11L, DRAFT.bizDate(), Map.of("note", "修改"), Map.of());
        assertThrows(BizException.class, () -> operations.prepareDraft(access, edited));
        assertThat(calls).containsExactly("prepare");
    }

    @Test
    void previewAndWriteShareDefaultsTotalsAndPurePluginsButOnlyWriteAllocatesIds() {
        var operations = operations(true, true);
        var candidate = operations.prepareDraft(ACCESS, DRAFT);
        assertThat(candidate.skipped()).isEmpty();
        assertThat(candidate.head().values()).containsEntry("note", "申请").containsEntry("total", "7");
        assertThat(candidate.entries().get("rows")).extracting(row -> row.values().get("amount")).containsExactly("2", "5");
        assertThat(calls).containsExactly("prepare", "next", "check");
        verifyNoInteractions(tables, jdbc, listener);
        calls.clear();
        when(tables.saveWithIds(eq(MODEL), eq(11L), eq(7L), any(), eq(false)))
                .thenReturn(new BillTableStore.Written(45L, Set.of(46L, 47L), Map.of()));
        operations.createDraft(ACCESS, DRAFT);
        var saved = ArgumentCaptor.forClass(BillSaveForm.class);
        verify(tables).saveWithIds(eq(MODEL), eq(11L), eq(7L), saved.capture(), eq(false));
        verify(listener).saved(new BillMutation(MODEL.objectKey(), 45L, candidate.head().values(), Set.of(46L, 47L), ACCESS.orgId()));
        assertThat(saved.getValue().values()).isEqualTo(candidate.head().values());
        assertThat(saved.getValue().entries().get("rows")).extracting(BillSaveForm.Row::values)
                .containsExactlyElementsOf(candidate.entries().get("rows").stream().map(row -> row.values()).toList());
        assertThat(calls).containsExactly("prepare", "next", "check", "post");
    }

    @Test
    void entryHooksRecomputeTotalsAndReceiveTheSavedRowIdentities() {
        var model = JsonMapper.builder().build().readValue("""
                {"objectKey":"example.office.request","name":"申请单","operations":["save"],
                 "entities":[{"id":"main","key":"head","fields":[
                    {"id":"sum","key":"total","name":"合计","type":"INTEGER","rules":{"sumFieldId":"amount"}}]},
                   {"id":"detail","key":"rows","name":"明细","fields":[
                    {"id":"amount","key":"amount","name":"数量","type":"INTEGER","required":true}]}],
                 "plugins":[
                   {"id":"first","key":"adjust","event":"save.beforeWrite","entityId":"detail","enabled":true,"bindings":{"count":"amount"}},
                   {"id":"last","key":"adjust","event":"save.afterWrite","entityId":"detail","enabled":true,"bindings":{"count":"amount"}}]}
                """, BillDefinitionForm.class);
        var access = new BillRuntimeReader.Access(model, 1, 7L, 11L, List.of("save"), BillFieldAccess.UNRESTRICTED);
        var handler = new BillOperationPlugin() {
            public String key() {
                return "adjust";
            }

            public String name() {
                return "调整数量";
            }

            public List<String> events() {
                return List.of("save.beforeWrite", "save.afterWrite");
            }

            public List<Parameter> parameters() {
                return List.of(new Parameter("count", "数量", List.of("INTEGER")));
            }

            public Map<String, Object> apply(Invocation invocation) {
                var row = invocation.row();
                calls.add(row.entityKey() + "/" + row.position() + "/" + row.id());
                return row.id() == null ? Map.of("count", Integer.toString(row.position() * 2)) : Map.of();
            }
        };
        var plugins = new BillPlugins(List.of(handler), List.of(), List.of());
        var references = new BillReferences(jdbc, mock(BillObjectReferences.class));
        var beans = new DefaultListableBeanFactory();
        var operations = new MetadataBillOperations(tables, references, new BillRuntimeWriter(tables, plugins, new DefaultFormulaCatalog(), references, beans.getBeanProvider(BillMutationListener.class)));
        when(tables.saveWithIds(eq(model), eq(11L), eq(7L), any(), eq(false))).thenAnswer(call -> {
            BillSaveForm command = call.getArgument(3);
            assertThat(command.values()).containsEntry("total", "6");
            var rows = command.entries().get("rows");
            return new BillTableStore.Written(45L, Set.of(46L, 47L), Map.of("rows", Map.of(rows.getFirst().temporaryKey(), 47L, rows.getLast().temporaryKey(), 46L)));
        });
        var draft = new BillDraft(11L, DRAFT.bizDate(), Map.of(), Map.of("rows", List.of(Map.of("amount", "1"), Map.of("amount", "1"))));
        operations.createDraft(access, draft);
        assertThat(calls).containsExactly("rows/1/null", "rows/2/null", "rows/1/47", "rows/2/46");
    }

    @Test
    void frozenFieldsCannotDeferRequiredValuesUntilAfterPush() {
        var model = JsonMapper.builder().build().readValue("""
                {"objectKey":"example.office.request","name":"申请单","operations":["save","submit"],"plugins":[],
                 "sourceLockedFields":["origin"],"entities":[{"key":"head","fields":[
                   {"id":"origin","key":"origin","name":"来源","type":"TEXT","rules":{"submitRequired":true}},
                   {"id":"memo","key":"memo","name":"说明","type":"TEXT","rules":{"submitRequired":true}}]}]}
                """, BillDefinitionForm.class);
        var access = new BillRuntimeReader.Access(model, 1, 7L, 11L, List.of("save"), BillFieldAccess.UNRESTRICTED);
        var operations = operations(true, true);
        var empty = new BillDraft(11L, DRAFT.bizDate(), Map.of(), Map.of());
        assertThat(assertThrows(BizException.class, () -> operations.prepareDraft(access, empty))).hasMessageContaining("来源");
        assertThat(assertThrows(BizException.class, () -> operations.createDraftWithReceipt(access, empty, Map.of()))).hasMessageContaining("来源");
        var draft = new BillDraft(11L, DRAFT.bizDate(), Map.of("origin", "外出"), Map.of());
        assertThat(operations.prepareDraft(access, draft).head().values()).containsEntry("origin", "外出");
        verifyNoInteractions(tables, jdbc, listener);
    }

    @Test
    void receiptRequiresUniqueInputKeysAndHttpRowsCannotSupplyThem() {
        var operations = operations(true, true);
        for (var wrong : List.of(Map.of("rows", List.of("one")), Map.of("rows", List.of("one", "one")),
                Map.of("rows", List.of("one", " ")), Map.of("unrelated", List.of("one", "two")))) {
            assertThrows(BizException.class, () -> operations.createDraftWithReceipt(ACCESS, DRAFT, wrong));
        }
        assertThat(calls).isEmpty();
        verifyNoInteractions(tables, jdbc, listener);
        var json = JsonMapper.builder().build();
        var input = json.readValue("{\"id\":null,\"values\":{},\"temporaryKey\":\"forged\"}", BillSaveForm.Row.class);
        assertThat(input.temporaryKey()).isNull();
        var internal = new BillSaveForm.Row(null, Map.of(), "retained");
        assertThat(internal.withValues(Map.of("amount", "2")).temporaryKey()).isEqualTo("retained");
        assertThat(json.writeValueAsString(internal)).doesNotContain("temporaryKey");
    }

    @Test
    void unsafeBeforeWriteStopsDependentStepsAndUnsafeValidatorsOnlyReduceCoverage() {
        var before = operations(false, true).prepareDraft(ACCESS, DRAFT);
        assertThat(before.head()).isNull();
        assertThat(before.entries()).isEmpty();
        assertThat(before.skipped()).anyMatch(reason -> reason.contains("first")).anyMatch(reason -> reason.contains("second"));
        assertThat(calls).isEmpty();
        var checked = operations(true, false).prepareDraft(ACCESS, DRAFT);
        assertThat(checked.head().values()).containsEntry("total", "7");
        assertThat(checked.skipped()).singleElement().asString().contains("check");
        assertThat(calls).containsExactly("prepare", "next");
        verifyNoInteractions(tables, jdbc);
    }

    @Test
    void explicitNullDoesNotTriggerDefaultAndOversizedEntriesAreRejected() {
        var operations = operations(true, true);
        var cleared = new BillDraft(11L, DRAFT.bizDate(), Collections.singletonMap("note", null), Map.of());
        var oversized = new BillDraft(11L, DRAFT.bizDate(), Map.of(), Map.of("rows", Collections.nCopies(101, Map.of())));
        assertThrows(BizException.class, () -> operations.prepareDraft(ACCESS, cleared));
        assertThrows(BizException.class, () -> operations.prepareDraft(ACCESS, oversized));
        assertThat(calls).isEmpty();
        verifyNoInteractions(tables, jdbc);
    }

    @Test
    void constantsCannotEscapeTheDeclaredEntityOrRowFilter() {
        var descriptor = BillDescriptors.published(MODEL, 1);
        assertThat(descriptor.fields().getFirst().defaulted()).isTrue();
        assertThat(descriptor.fields().getLast().writable()).isFalse();
        assertThat(descriptor.entries().getFirst().fields().getLast().filterFieldId()).isEqualTo("amount");
        var operations = operations(true, true);
        var query = new BillConstantQuery(1, 10, null, null, null);
        assertThrows(BizException.class, () -> operations.constantPage(ACCESS, "head", "item", query));
        assertThrows(BizException.class, () -> operations.constantPage(ACCESS, "rows", "item", query));
        assertThrows(BizException.class, () -> operations.constantPage(ACCESS, "detail", "amount", query));
        assertThrows(BizException.class, () -> operations.constantPage(ACCESS, "detail", "item", query));
        verifyNoInteractions(tables, jdbc);
    }

    private MetadataBillOperations operations(boolean prepareSafe, boolean checkSafe) {
        var plugins = new BillPlugins(List.of(new Hook("prepare", prepareSafe, calls), new Hook("next", true, calls),
                new Hook("check", checkSafe, calls), new Hook("post", true, calls)), List.of(), List.of());
        var references = new BillReferences(jdbc, mock(BillObjectReferences.class));
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("listener", listener);
        return new MetadataBillOperations(tables, references, new BillRuntimeWriter(tables, plugins, new DefaultFormulaCatalog(), references, beans.getBeanProvider(BillMutationListener.class)));
    }

    private record Hook(String key, boolean supportsPreparation, List<String> calls) implements BillOperationPlugin {
        public String name() {
            return key;
        }

        public List<String> events() {
            return List.of("save.beforeWrite", "save.validate", "save.afterWrite");
        }

        public List<Parameter> parameters() {
            return List.of(new Parameter("text", "事由", List.of("TEXT")));
        }

        public Map<String, Object> apply(Invocation invocation) {
            calls.add(key);
            return "prepare".equals(key) ? Map.of("text", invocation.arguments().get("text").toString().strip()) : Map.of();
        }
    }
}
