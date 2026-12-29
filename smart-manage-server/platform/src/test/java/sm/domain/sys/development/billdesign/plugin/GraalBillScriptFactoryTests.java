package sm.domain.sys.development.billdesign.plugin;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.contract.BillScript;
import sm.domain.sys.development.billdesign.contract.BillScriptFactory;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GraalBillScriptFactoryTests {
    private static final GraalBillScriptFactory FACTORY = new GraalBillScriptFactory();

    @AfterAll
    static void close() {
        FACTORY.shutdown();
    }

    @BillScript(key = "office.normalize.v1", name = "整理说明", events = "save.beforeWrite", parameters = @BillScript.Param(key = "text", name = "说明", types = "TEXT"), source = """
                    if (globalThis.ran || !Object.isFrozen(fields) || Object.keys(fields).join() !== 'text'
                        || typeof app !== 'undefined' || typeof userId !== 'undefined' || typeof orgId !== 'undefined'
                        || typeof load !== 'undefined' || typeof print !== 'undefined' || typeof console !== 'undefined') throw Error();
                    globalThis.ran = true;
                    return {text: fields.text?.trim() ?? null};
                    """)
    static class Normalize {
    }

    @BillScript(key = "office.invalid", name = "缺少版本", events = "save.validate", source = "return {};")
    static class Unversioned {
    }

    @BillScript(key = "office.fail.v2", name = "失败用例", events = "save.beforeWrite", parameters = @BillScript.Param(key = "text", name = "说明", types = "TEXT"), source = """
                    switch (fields.text) {
                        case 'host': Java.type('java.lang.String'); break;
                        case 'eval': eval('1'); break;
                        case 'budget': for (let index = 0; index < 30000; index++) globalThis.index = index; break;
                        case 'size': return {text: '字'.repeat(30000)};
                        case 'other': return {unbound: 'value'};
                        case 'nested': return {text: {unexpected: true}};
                        case 'missing': return {text: undefined};
                        case 'number': return {text: 123};
                        case 'array': return [];
                        default: throw Error(fields.text);
                    }
                    return {};
                    """)
    static class Invalid {
    }

    private static BillOperationPlugin.Invocation invocation(String text) {
        return new BillOperationPlugin.Invocation("demo.office.travel", 1, "save.beforeWrite", 3L, 2L, 1L, Collections.singletonMap("text", text));
    }

    @Test
    void onlyExplicitlyDeclaredVersionsAreAccepted() {
        assertThrows(IllegalArgumentException.class, () -> FACTORY.create(Object.class));
        assertThrows(IllegalArgumentException.class, () -> FACTORY.create(Unversioned.class));
    }

    @Test
    void receivesOnlyJsonFieldsAndFreshGlobalsOnEveryCall() {
        BillScriptFactory scripts = FACTORY;
        BillOperationPlugin normalize = scripts.create(Normalize.class);
        assertEquals("office.normalize.v1", normalize.key());
        assertEquals(List.of("save.beforeWrite"), normalize.events());
        assertEquals(List.of("TEXT"), normalize.parameters().getFirst().types());
        String literal = "'; throw Error(); //";
        assertEquals(Map.of("text", literal), normalize.apply(invocation(" " + literal + " ")));
        assertEquals(Collections.singletonMap("text", null), normalize.apply(invocation(null)));
        assertThrows(BizException.class, () -> normalize.apply(invocation("字".repeat(30000))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"host", "eval", "budget", "size", "other", "nested", "missing", "number", "array", "不可回显的异常正文"})
    void rejectsUnsafeExecutionAndInvalidChangesWithoutEchoingInput(String value) {
        var plugin = FACTORY.create(Invalid.class);
        var failure = assertThrows(BizException.class, () -> plugin.apply(invocation(value)));
        assertFalse(failure.getMessage().contains(value));
        assertNull(failure.getCause());
    }
}
