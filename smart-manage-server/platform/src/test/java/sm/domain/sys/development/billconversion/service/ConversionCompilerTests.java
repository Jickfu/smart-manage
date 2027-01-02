package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Aggregate;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Branch;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Condition;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Endpoint;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Entry;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Filter;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Mapping;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Probe;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Target;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Value;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Choice;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDocument.Data;
import sm.domain.sys.development.billdesign.contract.BillDocument.Reference;
import sm.domain.sys.development.billdesign.contract.BillDocument.Row;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.formula.contract.FormulaDefinition;
import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;
import sm.domain.sys.development.formula.service.DefaultFormulaCatalog;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversionCompilerTests {
    private static final LocalDate DATE = LocalDate.of(2024, 2, 28);
    private static final Endpoint SOURCE = new Endpoint("test.office.source", 1);
    private static final Endpoint TARGET = new Endpoint("test.office.target", 1);
    private static final Value BUSINESS_DATE = new Value("PARAMETER", "businessDate", null, null, null, null, null, null, null);
    private static final Value NUMBER = new Value("HEADER", "number", null, null, null, null, null, null, null);
    private static final Value EMPTY = new Value("NULL", null, null, null, null, null, null, null, null);
    private static final Value AMOUNT = source("sourceLines", "cost", null);
    private static final List<Choice> OPTIONS = List.of(new Choice("FOOD", "餐饮", false), new Choice("OLD", "旧选项", true));
    private static final BillDescriptor.Entry LINES = new BillDescriptor.Entry("sourceLines", "costs", "费用",
            List.of(new Field("cost", "costKey", "金额", "DECIMAL", null, null, List.of(), true, false, null, 10, 3, null)));
    private static final BillDescriptor.Entry ITEMS = new BillDescriptor.Entry("targetLines", "items", "项目", List.of(field("price", "DECIMAL")));
    private static final Filter POSITIVE = new Filter("ALL", List.of(new Condition(AMOUNT, "GT", "0")));
    private static final Entry EACH = new Entry("targetLines", "EACH", "sourceLines", POSITIVE);
    private static final Mapping PRICE = new Mapping(new Target("targetLines", "price"), AMOUNT, "ERROR", null);
    private static final BillDescriptor.Entry REQUESTED = new BillDescriptor.Entry("sourceLines", "costs", "申请明细", List.of(field("cost", "DECIMAL")));
    private static final Filter OVER_THREE = new Filter("ALL", List.of(new Condition(AMOUNT, "GT", "3")));
    private static final Entry PARTIAL = new Entry("targetLines", "EACH", "sourceLines", OVER_THREE, "cost", "price");
    private static final Data NO_VALUES = new Data(Map.of(), Map.of());
    private final ConversionCompiler compiler = new ConversionCompiler(new DefaultFormulaCatalog());

    @Test
    void bindsThreeArgumentSnapshotAndExecutesWithoutALocalDesignLibrary() {
        var source = descriptor(SOURCE, "METADATA", List.of(field("price", "DECIMAL")));
        var target = descriptor(TARGET, "METADATA", List.of(field("amount", "DECIMAL")));
        var signature = List.of(new Parameter("price", "单价", "DECIMAL"), new Parameter("qty", "数量", "DECIMAL"), new Parameter("places", "精度", "INTEGER"));
        var formula = new FormulaDefinition("custom.total.v1", "合计", null, signature, "DECIMAL", "multiplyRound.v1(price,qty,places)", List.of());
        var arguments = List.of(source("head", "price", null), literal("1.5"), literal("2"));
        var value = new Value("FUNCTION", formula.key(), null, null, null, null, arguments, null, null, formula);
        var request = rule(null, List.of(), head("amount", value));
        var result = calculate(request, source, target, document(new Data(Map.of("priceKey", "2.01"), Map.of()), List.of()), List.of());
        assertEquals(List.of(), result.issues());
        assertEquals("3.02", result.draft().values().get("amountKey"));
    }

    @ParameterizedTest
    @CsvSource({"METADATA,METADATA", "METADATA,CODE", "CODE,METADATA", "CODE,CODE"})
    void bindsStableIdentifiersAndKeepsProbeValuesOutOfDraft(String sourceKind, String targetKind) {
        var source = descriptor(SOURCE, sourceKind, List.of(field("title", "TEXT"), field("start", "DATE")));
        var target = descriptor(TARGET, targetKind, List.of(field("subject", "TEXT"), field("count", "DECIMAL")));
        var title = source("head", "title", null);
        var concat = function("concat.v1", literal("申请 · "), title);
        var interval = function("daysBetween.v1", source("head", "start", null), BUSINESS_DATE);
        var filter = new Filter("ANY", List.of(new Condition(title, "CONTAINS", "车"), new Condition(NUMBER, "EQ", "A01")));
        var branch = new Value("CONDITION", null, null, null, null, null, null, List.of(new Branch(filter, concat), new Branch(filter, literal("第二分支"))), literal("其他"));
        var rule = rule(filter, List.of(), head("subject", branch), head("count", interval));
        var data = new Data(Map.of("titleKey", "车费", "startKey", "2024-02-28"), Map.of());
        var probes = List.of(new Probe("自然日差", "DECIMAL", interval), new Probe("同日", "DECIMAL", function("daysBetween.v1", BUSINESS_DATE, BUSINESS_DATE)));
        var result = calculate(rule, source, target, document(data, List.of()), probes);
        assertEquals(List.of(), result.issues());
        assertEquals(Map.of("subjectKey", "申请 · 车费", "countKey", "2"), result.draft().values());
        assertEquals(6L, result.draft().expectedOrgId());
        assertEquals(LocalDate.of(2024, 3, 1), result.draft().bizDate());
        assertTrue(result.traces().stream().anyMatch(item -> item.description().contains("第1个分支")));
        assertEquals(List.of("2", "0"), result.traces().stream().filter(item -> "probe".equals(item.scope())).map(item -> item.value()).toList());
    }

    @ParameterizedTest
    @CsvSource({"METADATA,METADATA", "METADATA,CODE", "CODE,METADATA", "CODE,CODE"})
    void sameValueLinesPreserveSeparateReceiptKeysAcrossObjectKinds(String sourceKind, String targetKind) {
        var source = new BillDescriptor(SOURCE.objectKey(), "申请", 1, sourceKind, List.of(), List.of(LINES), List.of(Operation.QUERY, Operation.READ));
        var operations = List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT);
        var target = new BillDescriptor(TARGET.objectKey(), "明细单", 1, targetKind, List.of(), List.of(ITEMS), operations);
        var rule = rule(null, List.of(EACH), PRICE);
        if ("CODE".equals(targetKind)) {
            var unsupported = target;
            assertThrows(BizException.class, () -> ConversionPlanning.snapshot(rule, source, unsupported));
            assertThrows(BizException.class, () -> validate(rule, source, unsupported, List.of()));
            target = new BillDescriptor(TARGET.objectKey(), "明细单", 1, targetKind, List.of(), List.of(ITEMS),
                    List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT, Operation.ROW_RECEIPT));
        }
        var snapshot = ConversionPlanning.snapshot(rule, source, target);
        var result = calculate(rule, snapshot.source(), snapshot.target(), document(NO_VALUES, List.of(cost(53, "2.00"), cost(37, "2.00"))), List.of());
        assertEquals(List.of(), result.issues());
        assertEquals(List.of(Map.of("priceKey", "2.00"), Map.of("priceKey", "2.00")), result.draft().entries().get("items"));
        assertEquals(Map.of("items", List.of("53", "37")), PushLedger.rowKeys(result.rowSources()));
    }

    @Test
    void independentRangesPreserveBusinessOrderAndDoNotDeduplicateEqualAmounts() {
        var extra = new BillDescriptor.Entry("sourceOthers", "other", "其他费用", List.of(field("otherCost", "DECIMAL")));
        var source = descriptor(SOURCE, "METADATA", List.of(), LINES, extra);
        var target = descriptor(TARGET, "METADATA", List.of(field("sum", "DECIMAL"), field("count", "INTEGER"), field("first", "DECIMAL")), ITEMS);
        var rule = rule(null, List.of(EACH), PRICE, aggregate("sum", "SUM", POSITIVE, false),
                new Mapping(new Target("head", "count"), null, "ERROR", new Aggregate("sourceOthers", "COUNT", null, false)),
                aggregate("first", "FIRST", POSITIVE, false));
        var document = document(NO_VALUES, List.of(cost(80, "-1"), cost(59, "1.20"), cost(42, "1.20"), cost(5, "3.01")));
        var result = calculate(rule, source, target, document, List.of());
        assertEquals(List.of(), result.issues());
        assertEquals(Map.of("sumKey", "5.41", "countKey", "2", "firstKey", "1.20"), result.draft().values());
        assertEquals(List.of(Map.of("priceKey", "1.20"), Map.of("priceKey", "1.20"), Map.of("priceKey", "3.01")), result.draft().entries().get("items"));
        var prices = result.traces().stream().filter(item -> "price".equals(item.fieldId())).toList();
        assertEquals(1, prices.getFirst().row());
        assertEquals(List.of(59L), prices.getFirst().sourceRowIds());
        assertEquals(List.of(59L, 42L, 5L), result.traces().stream().filter(item -> "sum".equals(item.fieldId())).findFirst().orElseThrow().sourceRowIds());
        assertEquals(List.of(59L), result.traces().stream().filter(item -> "first".equals(item.fieldId())).findFirst().orElseThrow().sourceRowIds());
    }

    @Test
    void quantitySelectionFiltersOriginalValuesBeforeMappingAndAggregatingTheChosenRows() {
        var source = descriptor(SOURCE, "CODE", List.of(), REQUESTED);
        var target = descriptor(TARGET, "METADATA", List.of(field("sum", "DECIMAL"), field("count", "INTEGER"), field("first", "DECIMAL")), ITEMS);
        var rule = partial(List.of(PARTIAL), PRICE, aggregate("sum", "SUM", OVER_THREE, false), aggregate("count", "COUNT", null, false),
                aggregate("first", "FIRST", OVER_THREE, false));
        var document = document(NO_VALUES, List.of(cost(1, "1"), cost(49, "10"), cost(35, "10"), cost(8, "8")));
        var plan = compile(rule, source, target, List.of());
        assertEquals(List.of(49L, 35L, 8L), plan.eligible(document, DATE, "targetLines").stream().map(Row::id).toList());
        var result = plan.calculate(document, 6L, DATE, Map.of("sourceLines", Map.of(8L, BigDecimal.ONE, 49L, new BigDecimal("2.25"))));
        assertEquals(List.of(), result.issues());
        assertEquals(List.of(Map.of("priceKey", "2.25"), Map.of("priceKey", "1")), result.draft().entries().get("items"));
        assertEquals(Map.of("sumKey", "3.25", "countKey", "2", "firstKey", "2.25"), result.draft().values());
        assertEquals(List.of(49L, 8L), result.rowSources().get("items"));
        assertEquals(List.of(49L, 8L), result.traces().stream().filter(item -> "sum".equals(item.fieldId())).findFirst().orElseThrow().sourceRowIds());
        // 原始快照仍可用于落库前版本比对，设计试算也应使用筛选后的完整源数量。
        var preview = plan.calculate(document, 6L, DATE);
        assertEquals(Map.of("sumKey", "28", "countKey", "3", "firstKey", "10"), preview.draft().values());
        assertEquals(List.of(49L, 35L, 8L), preview.rowSources().get("items"));
    }

    @Test
    void partialDecimalsUseTheSmallerPrecisionAndPreserveExactQuantities() {
        var requested = new Field("cost", "costKey", "申请量", "DECIMAL", null, null, List.of(), true, true, null, 19, 6, null);
        var received = new Field("price", "priceKey", "到货量", "DECIMAL", null, null, List.of(), true, true, null, 18, 6, null);
        var source = descriptor(SOURCE, "CODE", List.of(), new BillDescriptor.Entry("sourceLines", "costs", "申请明细", List.of(requested)));
        var target = descriptor(TARGET, "METADATA", List.of(), new BillDescriptor.Entry("targetLines", "items", "到货明细", List.of(received)));
        var plan = compile(partial(List.of(PARTIAL), PRICE), source, target, List.of());
        var detail = plan.details().get("targetLines");
        assertEquals(18, detail.quantityPrecision());
        assertEquals(6, detail.quantityScale());
        var document = document(NO_VALUES, List.of(cost(7, "9999999999999.999999")));
        var selected = Map.of("sourceLines", Map.of(7L, new BigDecimal("999999999999.9999990000")));
        var result = plan.calculate(document, 6L, DATE, selected);
        assertEquals(List.of(Map.of("priceKey", "999999999999.999999")), result.draft().entries().get("items"));
        assertThrows(BizException.class, () -> detail.checkAmount(new BigDecimal("1000000000000.000000")));
        assertThrows(BizException.class, () -> detail.checkAmount(new BigDecimal("0.0000001")));
    }

    @Test
    void integralQuantityBindingsKeepLongRangeAndNeverRoundFractionalInput() {
        var requested = new Field("cost", "costKey", "数量", "INTEGER", null, null, List.of(), true, true, null, null, null, null);
        var received = new Field("price", "priceKey", "数量", "INTEGER", null, null, List.of(), true, true, null, null, null, null);
        var source = descriptor(SOURCE, "METADATA", List.of(), new BillDescriptor.Entry("sourceLines", "costs", "申请明细", List.of(requested)));
        var target = descriptor(TARGET, "METADATA", List.of(), new BillDescriptor.Entry("targetLines", "items", "到货明细", List.of(received)));
        var plan = compile(partial(List.of(PARTIAL), PRICE), source, target, List.of());
        var detail = plan.details().get("targetLines");
        assertEquals(19, detail.quantityPrecision());
        assertEquals(0, detail.quantityScale());
        var document = document(NO_VALUES, List.of(cost(7, Long.toString(Long.MAX_VALUE))));
        var result = plan.calculate(document, 6L, DATE, Map.of("sourceLines", Map.of(7L, new BigDecimal("9223372036854775807.00"))));
        assertEquals(List.of(Map.of("priceKey", "9223372036854775807")), result.draft().entries().get("items"));
        assertThrows(BizException.class, () -> detail.checkAmount(new BigDecimal("9223372036854775808")));
        assertThrows(BizException.class, () -> detail.checkAmount(new BigDecimal("1.1")));
        assertFalse(validate(partial(List.of(PARTIAL), PRICE), source, descriptor(TARGET, "METADATA", List.of(), ITEMS), List.of()).isEmpty());
    }

    @Test
    void partialSelectionsAreIsolatedBySourceEntryEvenWithIdenticalRowIds() {
        var otherSource = new BillDescriptor.Entry("sourceOthers", "other", "其他费用", REQUESTED.fields());
        var otherTarget = new BillDescriptor.Entry("otherTarget", "otherItems", "其他项目", ITEMS.fields());
        var source = descriptor(SOURCE, "METADATA", List.of(), REQUESTED, otherSource);
        var target = descriptor(TARGET, "METADATA", List.of(), ITEMS, otherTarget);
        var entry = new Entry("otherTarget", "EACH", "sourceOthers", null, "cost", "price");
        var otherPrice = new Mapping(new Target("otherTarget", "price"), source("sourceOthers", "cost", null), "ERROR", null);
        var plan = compile(partial(List.of(PARTIAL, entry), PRICE, otherPrice), source, target, List.of());
        var document = document(NO_VALUES, List.of(cost(31, "10.00")));
        var result = plan.calculate(document, 6L, DATE, Map.of("sourceLines", Map.of(31L, BigDecimal.valueOf(2))));
        assertEquals(List.of(Map.of("priceKey", "2")), result.draft().entries().get("items"));
        assertEquals(List.of(), result.draft().entries().get("otherItems"));
        assertEquals(List.of(), result.rowSources().get("otherItems"));
    }

    @Test
    void partialSelectionsRejectUnknownFilteredOrUnavailableRowsAndInvalidQuantitiesWithoutProducingDrafts() {
        var source = descriptor(SOURCE, "METADATA", List.of(), REQUESTED);
        var target = descriptor(TARGET, "METADATA", List.of(), ITEMS);
        var plan = compile(partial(List.of(PARTIAL), PRICE), source, target, List.of());
        var document = document(NO_VALUES, List.of(cost(1, "2"), cost(2, "9")));
        for (var amounts : List.of(Map.of(1L, BigDecimal.ONE), Map.of(3L, BigDecimal.ONE), Map.of(2L, BigDecimal.ZERO),
                Map.of(2L, new BigDecimal("-1")), Map.of(2L, new BigDecimal("0.001")), Map.of(2L, BigDecimal.TEN))) {
            var result = plan.calculate(document, 6L, DATE, Map.of("sourceLines", amounts));
            assertNull(result.draft());
            assertTrue(result.traces().isEmpty());
            assertEquals(1, result.issues().size());
        }
        assertNull(plan.calculate(document, 6L, DATE, Map.of()).draft());
        assertNull(plan.calculate(document, 6L, DATE, Map.of("missing", Map.of(2L, BigDecimal.ONE))).draft());
        var unfiltered = new Entry("targetLines", "EACH", "sourceLines", null, "cost", "price");
        var secured = compile(partial(List.of(unfiltered), PRICE), source, target, List.of());
        var hidden = document(NO_VALUES, List.of(new Row(7L, NO_VALUES)));
        assertNull(secured.calculate(hidden, 6L, DATE, Map.of("sourceLines", Map.of(7L, BigDecimal.ONE))).draft());
        assertNull(secured.calculate(document(NO_VALUES, List.of(cost(7L, "0"))), 6L, DATE).draft());
    }

    @Test
    void controllingQuantitiesRequiresRepeatableSingleAssociationAndDirectEqualPrecisionMapping() {
        var source = descriptor(SOURCE, "METADATA", List.of(), REQUESTED);
        var target = descriptor(TARGET, "METADATA", List.of(), ITEMS);
        var fixed = new Mapping(PRICE.target(), literal("1.00"), "ERROR", null);
        var dangling = new Entry("targetLines", "EACH", "sourceLines", null, "cost", null);
        for (var request : List.of(rule(null, List.of(PARTIAL), PRICE), partial(List.of(PARTIAL), fixed),
                partial(List.of(PARTIAL)), partial(List.of(dangling), PRICE))) {
            assertFalse(validate(request, source, target, List.of()).isEmpty());
        }
        var request = partial(List.of(PARTIAL), PRICE);
        var mismatch = descriptor(SOURCE, "METADATA", List.of(), LINES);
        assertFalse(validate(request, mismatch, target, List.of()).isEmpty());
        var other = new BillDescriptor.Entry("other", "other", "其他明细", List.of());
        var duplicate = partial(List.of(PARTIAL, new Entry("other", "EACH", "sourceLines", null)), PRICE);
        assertFalse(validate(duplicate, source, descriptor(TARGET, "METADATA", List.of(), ITEMS, other), List.of()).isEmpty());
        var unknown = new Entry("targetLines", "EACH", "sourceLines", null, "cost", "unknown");
        assertThrows(BizException.class, () -> compiler.validateDraft(partial(List.of(unknown), PRICE), source, target));
        var empty = new Entry("targetLines", "EMPTY", null, null, "cost", "price");
        assertThrows(BizException.class, () -> compiler.checkStructure(partial(List.of(empty)), List.of()));
    }

    @Test
    void emptyRangeAndNullSummandsRemainDistinct() {
        var source = descriptor(SOURCE, "CODE", List.of(), LINES);
        var target = descriptor(TARGET, "METADATA", List.of(field("sum", "DECIMAL"), field("count", "INTEGER"), field("first", "DECIMAL")), ITEMS);
        var entries = List.of(new Entry("targetLines", "EMPTY", null, null));
        var rule = rule(null, entries, aggregate("sum", "SUM", null, false), aggregate("count", "COUNT", null, false), aggregate("first", "FIRST", null, false));
        var empty = calculate(rule, source, target, document(NO_VALUES, List.of()), List.of());
        assertEquals(Map.of("sumKey", "0", "countKey", "0"), empty.draft().values());
        assertEquals(Map.of("items", List.of()), empty.draft().entries());
        var rows = document(NO_VALUES, List.of(cost(1, null), cost(2, "3.00")));
        var failed = calculate(rule, source, target, rows, List.of());
        assertNull(failed.draft());
        assertTrue(failed.traces().isEmpty());
        assertTrue(failed.issues().getFirst().message().contains("第1行"));
        var skipped = calculate(rule(null, entries, aggregate("sum", "SUM", null, true)), source, target, rows, List.of());
        assertEquals("3", skipped.draft().values().get("sumKey"));
        assertEquals(List.of(2L), skipped.traces().getLast().sourceRowIds());
    }

    @Test
    void booleanFalseAndEmptyCollectionsAreValuesAndExplicitNullDiffersFromOmission() {
        var source = descriptor(SOURCE, "METADATA", List.of());
        var target = descriptor(TARGET, "METADATA", List.of(field("enabled", "BOOLEAN"), field("choices", "MULTI_ENUM"), field("empty", "TEXT"), field("default", "TEXT")));
        var rule = rule(null, List.of(), head("enabled", literal(false)), head("choices", literal(List.of())),
                new Mapping(new Target("head", "empty"), EMPTY, "NULL", null), new Mapping(new Target("head", "default"), EMPTY, "OMIT", null));
        var result = calculate(rule, source, target, document(NO_VALUES, List.of()), List.of());
        var values = result.draft().values();
        assertEquals(false, values.get("enabledKey"));
        assertEquals(List.of(), values.get("choicesKey"));
        assertTrue(values.containsKey("emptyKey"));
        assertNull(values.get("emptyKey"));
        assertFalse(values.containsKey("defaultKey"));
    }

    @Test
    void protectedReferencesFailClosedEvenInConditionsAndWhenDefaulting() {
        var ref = new BillObjectRef("test.office.other", 1, "title", List.of(new BillObjectRef.Property("field:active", "启用状态", "BOOLEAN")));
        var field = new Field("linked", "linkKey", "引用", "REFERENCE", null, "BILL", List.of(), true, false, null, null, null, ref);
        var source = descriptor(SOURCE, "METADATA", List.of(field));
        var target = descriptor(TARGET, "METADATA", List.of(field, field("enabled", "BOOLEAN")));
        var projected = source("head", "linked", "field:active");
        var assignment = new Mapping(new Target("head", "enabled"), projected, "OMIT", null);
        var copy = head("linked", source("head", "linked", null));
        var rule = rule(null, List.of(), copy, assignment);
        var reference = new Reference(7L, "A01", "甲", Map.of("field:active", "false"));
        var result = calculate(rule, source, target, referenceDocument(reference), List.of());
        assertEquals(Map.of("linkKey", "7", "enabledKey", false), result.draft().values());
        var missing = referenceDocument(new Reference(7L, "A01", "甲"));
        assertNull(calculate(rule, source, target, missing, List.of()).draft());
        var empty = referenceDocument(new Reference(7L, "A01", "甲", Collections.singletonMap("field:active", null)));
        assertEquals(Map.of("linkKey", "7"), calculate(rule, source, target, empty, List.of()).draft().values());
        var denied = referenceDocument(new Reference(7L, null, null));
        assertNull(calculate(rule, source, target, denied, List.of()).draft());
        var filter = new Filter("ANY", List.of(new Condition(NUMBER, "EQ", "A01"), new Condition(projected, "EMPTY", null)));
        assertThrows(BizException.class, () -> applies(rule(filter, List.of()), source, denied, DATE));
        var privateId = new Filter("ALL", List.of(new Condition(source("head", "linked", "id"), "EQ", "7")));
        assertEquals(3, validate(rule(privateId, List.of(), head("linked", literal("7")), head("enabled", source("head", "linked", "field:hidden"))), source, target, List.of()).size());
    }

    @Test
    void validationReportsAllAffectedTargetsWithoutCrossBindingOrOverwritingManagedFields() {
        var source = descriptor(SOURCE, "METADATA", List.of(), LINES);
        var owned = new Field("total", "total", "合计", "DECIMAL", null, null, List.of(), false, true, null, 16, 2, null);
        var required = new Field("reason", "reason", "事由", "TEXT", null, null, List.of(), true, true, 80, null, null, null);
        var defaulted = new Field("detail", "detail", "备注", "TEXT", null, null, List.of(), true, true, 80, null, null, null, true);
        var target = descriptor(TARGET, "METADATA", List.of(owned, required, defaulted, field("sum", "DECIMAL")), ITEMS);
        var cross = new Mapping(new Target("targetLines", "price"), source("other", "cost", null), "ERROR", null);
        var rule = rule(null, List.of(EACH), cross, head("total", literal("20")), head("sum", AMOUNT), head("gone", NUMBER));
        compiler.checkStructure(rule, List.of());
        var issues = validate(rule, source, target, List.of());
        assertEquals(List.of("price", "total", "sum", "gone", "reason"), issues.stream().map(ConversionIssueVO::fieldId).toList());
        assertEquals("targetLines", issues.getFirst().scope());
    }

    @Test
    void requiredConstantsMustBeUsableBeforePublication() {
        var source = descriptor(SOURCE, "METADATA", List.of());
        var title = new Field("title", "title", "事由", "TEXT", null, null, List.of(), true, true, 80, null, null, null);
        var options = new Field("options", "options", "类别", "MULTI_ENUM", null, null, List.of(new Choice("AA", "甲", false)), true, true, null, null, null, null);
        var target = descriptor(TARGET, "METADATA", List.of(title, options));
        var rule = rule(null, List.of(), head("title", literal("   ")), head("options", literal(List.of())));
        assertEquals(List.of("title", "options"), validate(rule, source, target, List.of()).stream().map(ConversionIssueVO::fieldId).toList());
    }

    @Test
    void datePrecisionAndInputTypeErrorsFailBeforeCandidateIsReturned() {
        var source = descriptor(SOURCE, "METADATA", List.of(), LINES);
        var target = descriptor(TARGET, "METADATA", List.of(field("amount", "DECIMAL"), field("date", "DATE"), field("choices", "MULTI_ENUM")), ITEMS);
        var rule = rule(null, List.of(EACH), head("amount", literal("1000.00")), head("date", literal("2023-02-29")), head("choices", literal(List.of("OLD"))));
        assertEquals(3, validate(rule, source, target, List.of()).size());
        var range = rule(null, List.of(EACH), head("amount", function("daysBetween.v1", literal("2024-03-01"), literal("2024-02-29"))));
        var reversed = calculate(range, source, target, document(NO_VALUES, List.of()), List.of());
        assertNull(reversed.draft());
        assertEquals("amount", reversed.issues().getFirst().fieldId());
        var rows = document(NO_VALUES, List.of(cost(1L, "-1.00"), cost(2L, "5.00"), cost(3L, "2.001")));
        var rowError = calculate(rule(null, List.of(EACH), PRICE), source, target, rows, List.of());
        assertEquals(2, rowError.issues().getFirst().row());
        assertTrue(rowError.issues().getFirst().message().contains("第3行"));
    }

    @Test
    void draftsRetainMissingSourcesButRejectContradictoryOrForgedBindings() {
        var source = descriptor(SOURCE, "METADATA", List.of(), LINES);
        var target = descriptor(TARGET, "METADATA", List.of(field("title", "TEXT")), ITEMS);
        var removed = rule(null, List.of(EACH), head("title", source("head", "oldTitle", null)));
        compiler.validateDraft(removed, source, target);
        assertEquals("title", validate(removed, source, target, List.of()).getFirst().fieldId());
        var mapping = head("title", NUMBER);
        for (var invalid : List.of(rule(null, List.of(EACH), mapping, mapping), rule(null, List.of(EACH, EACH)),
                rule(null, List.of(EACH), head("removed", NUMBER)), rule(null, List.of(EACH), head("title", AMOUNT)), rule(null, List.of(), PRICE))) {
            assertThrows(BizException.class, () -> compiler.validateDraft(invalid, source, target));
        }
    }

    @Test
    void onlyIndependentBasicDataReferencesCanHoldConstants() {
        var options = new Field("choices", "choices", "地区", "MULTI_REFERENCE", "area", "BASIC", List.of(), true, false, null, null, null, null);
        var filtered = new Field("child", "child", "下级地区", "REFERENCE", "area", "BASIC", List.of(), true, false, null, null, null, null, false, "choices");
        var wrongCategory = new Field("other", "other", "物料", "MULTI_REFERENCE", "goods", "BASIC", List.of(), true, false, null, null, null, null);
        var source = descriptor(SOURCE, "METADATA", List.of(options, wrongCategory));
        var target = descriptor(TARGET, "METADATA", List.of(options, filtered));
        var code = descriptor(TARGET, "CODE", List.of(options));
        var ids = List.of("9223372036854775807", "2");
        var valid = rule(null, List.of(), head("choices", literal(ids)));
        compiler.validateDraft(valid, source, target);
        assertEquals(ids, calculate(valid, source, target, document(NO_VALUES, List.of()), List.of()).draft().values().get("choices"));
        assertThrows(BizException.class, () -> compiler.validateDraft(valid, source, code));
        var comparison = new Filter("ALL", List.of(new Condition(source("head", "choices", null), "CONTAINS", "1")));
        var conditional = new Value("CONDITION", null, null, null, null, null, null, List.of(new Branch(comparison, EMPTY)), literal("1"));
        var invalid = rule(null, List.of(), head("choices", source("head", "other", null)), head("child", conditional));
        assertThrows(BizException.class, () -> compiler.validateDraft(invalid, source, target));
        assertEquals(2, validate(invalid, source, target, List.of()).size());
        assertEquals(1, validate(rule(comparison, List.of()), source, target, List.of()).size());
        var reference = source("head", "choices", "name");
        assertEquals(1, validate(rule(null, List.of()), source, target, List.of(new Probe("名称", "TEXT", reference))).size());
    }

    @Test
    void typedComparisonsUseDecimalValueDateTimeAndEnumCode() {
        var source = descriptor(SOURCE, "CODE", List.of(field("amount", "DECIMAL"), field("time", "DATETIME"), field("options", "MULTI_ENUM")));
        var row = new Data(Map.of("amountKey", "1.00", "timeKey", "2024-01-01T17:30", "optionsKey", List.of("FOOD")), Map.of());
        var filter = new Filter("ALL", List.of(new Condition(source("head", "amount", null), "EQ", "1"),
                new Condition(source("head", "time", null), "LE", "2024-01-01T17:30:00"),
                new Condition(source("head", "time", null), "EQ", "2024-01-01 17:30:00"),
                new Condition(source("head", "time", null), "LT", "2024-01-01 17:30:00.000000001"),
                new Condition(source("head", "options", null), "CONTAINS", "FOOD")));
        assertTrue(applies(rule(filter, List.of()), source, document(row, List.of()), DATE));
        assertTrue(applies(rule(new Filter("ANY", List.of()), List.of()), source, document(row, List.of()), DATE));
        var invalid = rule(new Filter("ALL", List.of(new Condition(source("head", "options", null), "CONTAINS", "餐饮"))), List.of());
        assertThrows(BizException.class, () -> applies(invalid, source, document(row, List.of()), DATE));
    }

    @Test
    void targetRowLimitAppliesAfterFilteringAndNeverTruncates() {
        var source = descriptor(SOURCE, "CODE", List.of(), LINES);
        var target = descriptor(TARGET, "METADATA", List.of(), ITEMS);
        var rule = rule(null, List.of(EACH), PRICE);
        var lines = java.util.stream.LongStream.rangeClosed(1, 101).mapToObj(index -> cost(index, "1")).toList();
        var document = document(NO_VALUES, lines);
        var result = calculate(rule, source, target, document, List.of());
        assertNull(result.draft());
        assertEquals("targetLines", result.issues().getFirst().scope());
        assertTrue(result.issues().getFirst().message().contains("100"));
        var accepted = calculate(rule, source, target, document(NO_VALUES, lines.subList(0, 100)), List.of());
        assertEquals(100, accepted.draft().entries().get("items").size());
    }

    @Test
    void unmatchedRuleReturnsNoDraftWhileBadStructureIsRejectedEvenForDrafts() {
        var source = descriptor(SOURCE, "CODE", List.of());
        var target = descriptor(TARGET, "CODE", List.of(field("title", "TEXT")));
        var filter = new Filter("ALL", List.of(new Condition(NUMBER, "NE", "A01")));
        var plan = compiler.compile(rule(filter, List.of(), head("title", NUMBER)), source, target, List.of(), new ArrayList<>());
        assertFalse(plan.matches(document(NO_VALUES, List.of()), DATE));
        var incomplete = rule(null, List.of(), head("title", null));
        compiler.checkStructure(incomplete, List.of());
        assertEquals(1, validate(incomplete, source, target, List.of()).size());
        var unnamed = List.of(new Probe("  ", "TEXT", NUMBER), new Probe(null, "DATE", BUSINESS_DATE));
        compiler.checkStructure(incomplete, unnamed);
        assertEquals(3, validate(incomplete, source, target, unnamed).size());
        var noCondition = new Value("CONDITION", null, null, null, null, null, null, List.of(new Branch(new Filter("ALL", List.of()), NUMBER)), NUMBER);
        assertEquals(1, validate(rule(null, List.of(), head("title", noCondition)), source, target, List.of()).size());
        var extra = new Value("HEADER", "number", null, null, null, "注入", null, null, null);
        var nested = function("concat.v1", NUMBER, function("concat.v1", NUMBER, NUMBER));
        for (var invalid : List.of(extra, nested, literal(123), literal(Map.of("invalid", 1)), source("head", "__proto__", null))) {
            assertThrows(BizException.class, () -> compiler.checkStructure(rule(null, List.of(), head("title", invalid)), List.of()));
        }
        assertThrows(BizException.class, () -> compiler.checkStructure(incomplete, Collections.nCopies(11, new Probe("探针", "TEXT", NUMBER))));
    }

    private ConversionCompiler.Calculation calculate(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target, BillDocument document, List<Probe> probes) {
        var plan = compile(rule, source, target, probes);
        assertTrue(plan.matches(document, DATE.plusDays(2)));
        return plan.calculate(document, 6L, DATE.plusDays(2));
    }

    private ConversionCompiler.Plan compile(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target, List<Probe> probes) {
        compiler.checkStructure(rule, probes);
        var issues = new ArrayList<ConversionIssueVO>();
        var plan = compiler.compile(rule, source, target, probes, issues);
        assertEquals(List.of(), issues);
        return plan;
    }

    private List<ConversionIssueVO> validate(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target, List<Probe> probes) {
        var issues = new ArrayList<ConversionIssueVO>();
        compiler.compile(rule, source, target, probes, issues);
        return issues;
    }

    private boolean applies(ConversionRuleForm rule, BillDescriptor source, BillDocument document, LocalDate businessDate) {
        return new ConversionExpressions(source, null, new DefaultFormulaCatalog()).filter(rule.condition()).test(new ConversionExpressions.Frame(document, businessDate, null));
    }

    private static ConversionRuleForm rule(Filter condition, List<Entry> entries, Mapping... mappings) {
        return new ConversionRuleForm(1, SOURCE, TARGET, BUSINESS_DATE, condition, entries, List.of(mappings), List.of(), false, List.of());
    }

    private static ConversionRuleForm partial(List<Entry> entries, Mapping... mappings) {
        return new ConversionRuleForm(1, SOURCE, TARGET, BUSINESS_DATE, null, entries, List.of(mappings), List.of(), true, List.of());
    }

    private static BillDescriptor descriptor(Endpoint endpoint, String kind, List<Field> fields, BillDescriptor.Entry... entries) {
        return new BillDescriptor(endpoint.objectKey(), "测试单据", endpoint.version(), kind, fields, List.of(entries), List.of());
    }

    private static Field field(String id, String type) {
        return new Field(id, id + "Key", id, type, null, null, type.contains("ENUM") ? OPTIONS : List.of(), true, false, 80, 5, 2, null);
    }

    private static Value source(String scope, String fieldId, String propertyId) {
        return new Value("FIELD", null, scope, fieldId, propertyId, null, null, null, null);
    }

    private static Value literal(Object value) {
        return new Value("LITERAL", null, null, null, null, value, null, null, null);
    }

    private static Value function(String key, Value first, Value second) {
        return new Value("FUNCTION", key, null, null, null, null, List.of(first, second), null, null);
    }

    private static Mapping head(String id, Value value) {
        return new Mapping(new Target("head", id), value, "ERROR", null);
    }

    private static Mapping aggregate(String id, String mode, Filter filter, boolean skipNull) {
        return new Mapping(new Target("head", id), "COUNT".equals(mode) ? null : AMOUNT, "OMIT", new Aggregate("sourceLines", mode, filter, skipNull));
    }

    private static Row cost(long id, String price) {
        return new Row(id, new Data(Collections.singletonMap("costKey", price), Map.of()));
    }

    private static BillDocument referenceDocument(Reference reference) {
        return document(new Data(Map.of("linkKey", "7"), Map.of("linkKey", List.of(reference))), List.of());
    }

    private static BillDocument document(Data head, List<Row> costs) {
        return new BillDocument(new BillPage.Item(1L, 0, "A01", DATE, "B"), head, Map.of("costs", costs, "other", List.of(cost(31, "1.20"), cost(32, "1.20"))));
    }

    @Test
    void additionalSumsRequireNewRowsWhenAppending() {
        var key = List.of("material");
        var sums = new ConversionRuleForm.Grouping(List.of(), key, List.of(), Map.of("amount", "SUM"), true);
        assertFalse(PushGrouping.canMergeExisting(sums));
        assertTrue(PushGrouping.canMergeExisting(new ConversionRuleForm.Grouping(List.of(), key, List.of(), Map.of(), true)));
    }
}
