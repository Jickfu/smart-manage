package sm.domain.sys.development.formula.service;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.formula.contract.FormulaCalls;
import sm.domain.sys.development.formula.contract.FormulaDefinition;
import sm.domain.sys.development.formula.contract.FormulaFunction;
import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DefaultFormulaCatalogTests {
    private static final String KEY = "custom.discount.v1";
    private static final List<Parameter> PARAMETERS = List.of(new Parameter("amount", "金额", "DECIMAL"));
    private final DefaultFormulaCatalog catalog = new DefaultFormulaCatalog();

    @Test
    void exactDecimalNullAndDateSemantics() {
        assertThat(catalog.evaluate("multiplyRound.v1", List.of("-1.005", "1", "2"))).isEqualTo("-1.01");
        assertThat(catalog.evaluate("add.v1", List.of("9007199254740992", "0.01"))).isEqualTo("9007199254740992.01");
        assertThat(catalog.evaluate("daysBetween.v1", List.of("2024-02-29", "2024-02-29"))).isEqualTo("0");
        assertThat(catalog.evaluate("concat.v1", Arrays.asList("事由", null))).isNull();
        assertThrows(BizException.class, () -> catalog.evaluate("daysBetween.v1", List.of("2024-02-30", "2024-03-01")));
        assertThrows(BizException.class, () -> catalog.evaluate("exceeds.v1", List.of("2", 3)));
        assertThrows(BizException.class, () -> catalog.evaluate("multiplyRound.v1", List.of("2", "3", "19")));
        assertThrows(BizException.class, () -> catalog.evaluate("multiplyRound.v1", List.of("2", "3")));
        assertThrows(BizException.class, () -> catalog.require("multiplyRound.v2"));
    }

    @Test
    void comparesExamplesByDeclaredTypeAndRejectsInvalidExpectations() {
        var amount = catalog.require("multiplyRound.v1");
        assertThat(catalog.matches(amount, "95.00", "95")).isTrue();
        assertThat(catalog.matches(amount, "9007199254740992.01", "9007199254740992.02")).isFalse();
        assertThat(catalog.matches(catalog.require("daysBetween.v1"), "2", "02")).isTrue();
        assertThat(catalog.matches(catalog.require("concat.v1"), "95.00", "95")).isFalse();
        assertThrows(BizException.class, () -> catalog.matches(amount, "95.00", "无效金额"));
        assertThrows(BizException.class, () -> catalog.matches(catalog.require("exceeds.v1"), true, "true"));
        var dateTime = new FormulaDefinition(KEY, "时间", null, PARAMETERS, "DATETIME", "'2030-04-02T12:00'", List.of());
        assertThat(catalog.matches(catalog.require(KEY, dateTime), "2030-04-02T12:00", "2030-04-02T12:00:00")).isTrue();
        var clock = new FormulaDefinition(KEY, "报修时间", null, List.of(new Parameter("reportedAt", "报修时间", "DATETIME")), "DATETIME", "reportedAt", List.of());
        var function = catalog.compile(KEY, clock);
        assertThat(function.apply(List.of("2030-05-01 23:59:59"))).isEqualTo("2030-05-01T23:59:59");
        assertThat(function.apply(List.of("2030-05-01 23:59:59.000000001"))).isEqualTo("2030-05-01T23:59:59.000000001");
        assertThat(catalog.matches(function.signature(), function.apply(List.of("2030-05-01 23:59")), "2030-05-01T23:59:00")).isTrue();
        assertThat(catalog.matches(function.signature(), "2030-05-01 23:59:59", "2030-05-01T23:59:59.000001")).isFalse();
    }

    @Test
    void portableFormulasAreFrozenAndRecompiledAgainstDeployedContracts() {
        var discount = formula(KEY, "multiplyRound.v1(amount, 0.95, 2)");
        var total = formula("custom.total.v1", "add.v1(custom.discount.v1(amount), 10)", discount);
        var json = JsonMapper.builder().build();
        var snapshot = json.readValue(json.writeValueAsString(total), FormulaDefinition.class);
        assertThat(catalog.evaluate(total.key(), snapshot, List.of("100"))).isEqualTo("105.00");
        assertThat(FormulaCalls.references("concat.v1('custom.skip.v1(amount)', custom.trim.v1(value))")).containsExactly("concat.v1", "custom.trim.v1");
        var jsonCall = json.valueToTree(java.util.Map.of("kind", "FUNCTION", "key", total.key(), "formula", snapshot));
        assertThat(FormulaCalls.keys(jsonCall)).containsExactlyInAnyOrderElementsOf(Set.of(total.key(), KEY, "add.v1", "multiplyRound.v1"));
        var tampered = new FormulaDefinition(KEY, "折扣", null, PARAMETERS, "DECIMAL", "amount", List.of(), discount.digest());
        assertThrows(BizException.class, () -> catalog.compile(KEY, tampered));
        assertThrows(BizException.class, () -> catalog.compile("add.v1", discount));
        assertThrows(BizException.class, () -> catalog.compile("add.v1", formula("add.v1", "amount")));
    }

    @Test
    void rejectsWrongTypeUnknownNamesCyclesAndOversizedExpressions() {
        for (var invalid : List.of("concat.v1(amount, 'x')", "add.v1(amount)", "add.v1(amount, true)", "add.v1(amount, unknown)",
                "custom.missing.v1(amount)", "amount + 1", "amount;delete()", "add.v1(".repeat(8) + "amount" + ",1)".repeat(8))) {
            assertThrows(BizException.class, () -> catalog.compile(KEY, formula(KEY, invalid)));
        }
        var original = formula(KEY, "amount");
        var cycle = formula(KEY, "custom.discount.v1(amount)", original);
        assertThrows(BizException.class, () -> catalog.compile(KEY, cycle));
        var huge = "amount";
        for (int index = 0; index < 5; index++) {
            huge = "add.v1(" + huge + "," + huge + ")";
        }
        var repeated = formula("custom.total.v1", "add.v1(custom.discount.v1(amount), custom.discount.v1(amount))", formula(KEY, huge));
        assertThrows(BizException.class, () -> catalog.compile(repeated.key(), repeated));
    }

    @Test
    void javaFunctionsCannotReplaceBuiltinsOrReturnUndeclaredValues() {
        var extension = new FormulaFunction() {
            public FormulaSignature signature() {
                return new FormulaSignature("verify.v1", "检查", "扩展", null, "JAVA", PARAMETERS, "BOOLEAN", null);
            }

            public Object apply(List<Object> arguments) {
                return "wrong";
            }
        };
        var functions = new DefaultFormulaCatalog(List.of(extension));
        assertThrows(BizException.class, () -> functions.evaluate("verify.v1", List.of("1")));
        assertThrows(BizException.class, () -> new DefaultFormulaCatalog(List.of(extension, extension)));
    }

    private FormulaDefinition formula(String key, String expression, FormulaDefinition... dependencies) {
        return new FormulaDefinition(key, "折扣", null, PARAMETERS, "DECIMAL", expression, List.of(dependencies));
    }
}
