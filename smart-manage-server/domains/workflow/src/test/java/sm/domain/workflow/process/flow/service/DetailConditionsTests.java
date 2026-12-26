package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.FieldType;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DetailConditionsTests {
    private static final Map<String, Map<String, FieldType>> COLUMNS = Map.of("entries", Map.of("amount", FieldType.NUMBER, "item", FieldType.TEXT));
    private static final Map<String, Object> INPUT = Map.of("entries", List.of(Map.of("amount", "100.20", "item", "交通"), Map.of("amount", "510.80", "item", "住宿")));
    private static final String TRANSPORT = """
            {"field":"item","operator":"EQ","value":"交通"}
            """;
    private static final String LARGE = """
            {"field":"amount","operator":"GT","value":"500"}
            """;

    private String selection(String aggregate, String filter) {
        return """
                {"collection":"entries","aggregate":"%s","filter":{"logic":"AND","rules":[%s]}}
                """.formatted(aggregate, filter);
    }

    private boolean evaluate(String source, Map<String, ?> values) {
        JsonNode condition = FlowRules.read(source);
        FlowRules.validate(condition, Map.of(), COLUMNS, 0);
        return FlowRules.matches(condition, Map.of(), COLUMNS, values);
    }

    private String numeric(String aggregate, String target) {
        return """
                {"collection":"entries","aggregate":"%s","field":"amount","operator":"EQ","value":"%s"}
                """.formatted(aggregate, target);
    }

    @Test
    void conjunctionMustMatchWithinOneRow() {
        assertFalse(evaluate(selection("ANY", TRANSPORT + "," + LARGE), INPUT));
        assertTrue(evaluate(selection("ANY", TRANSPORT + "," + LARGE.replace("500", "100")), INPUT));
        String separate = """
                {"logic":"AND","rules":[%s,%s]}
                """.formatted(selection("ANY", TRANSPORT), selection("ANY", LARGE));
        assertTrue(evaluate(separate, INPUT));
        assertFalse(evaluate(selection("ALL", LARGE), INPUT));
        assertFalse(evaluate(selection("ALL", LARGE), Map.of("entries", "[]")));
        assertFalse(evaluate(selection("ANY", LARGE), Map.of("entries", "[]")));
        assertThrows(BizException.class, () -> evaluate(selection("ANY", selection("ANY", LARGE)), INPUT));
    }

    @Test
    void sampleAndStoredValuesUseSameDecimalRules() {
        var sample = Map.of("entries", FlowRules.write(INPUT.get("entries")));
        assertTrue(evaluate(numeric("COUNT", "2"), sample));
        assertTrue(evaluate(numeric("SUM", "611.00"), sample));
        assertTrue(evaluate(numeric("MAX", "510.8"), INPUT));
        assertTrue(evaluate(numeric("MIN", "100.2"), INPUT));
        assertTrue(evaluate(numeric("COUNT", "0"), Map.of()));
        assertTrue(evaluate(numeric("SUM", "0"), Map.of()));
        assertFalse(evaluate(numeric("MIN", "0"), Map.of()));
        assertFalse(evaluate(numeric("MAX", "0"), Map.of()));
        assertTrue(evaluate(selection("ANY", """
                {"field":"amount","operator":"EMPTY"}
                """), Map.of("entries", List.of(Map.of("amount", "   ")))));
        assertThrows(BizException.class, () -> evaluate(numeric("SUM", "0").replace("amount", "item"), INPUT));
    }
}
