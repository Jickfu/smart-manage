package sm.domain.sys.development.formula.contract;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/** 设计稿、交付清单和扩展诊断共用的函数引用。仅抽取依赖，表达式是否合法由编译器决定。 */
public final class FormulaCalls {
    // 单引号内的函数名只是普通文本，不能据此创建依赖。
    private static final Pattern REFERENCE = Pattern.compile("'[^'\\r\\n]*'|(?<![A-Za-z0-9_.])([A-Za-z][A-Za-z0-9_.]*\\.v[1-9][0-9]{0,8})\\s*\\(");

    private FormulaCalls() {
    }

    public static Set<String> references(String expression) {
        var result = new LinkedHashSet<String>();
        var matcher = REFERENCE.matcher(expression);
        while (matcher.find()) {
            if (matcher.group(1) != null) {
                result.add(matcher.group(1));
            }
        }
        return result;
    }

    public static List<JsonNode> bindings(JsonNode model) {
        var calls = new ArrayList<JsonNode>();
        collect(model, calls);
        return calls;
    }

    private static void collect(JsonNode node, List<JsonNode> calls) {
        if (node.isObject() && "FUNCTION".equals(node.path("kind").asString(""))) {
            calls.add(node);
            collect(node.path("arguments"), calls);
        } else if (node.isObject() || node.isArray()) {
            for (var item : node) {
                collect(item, calls);
            }
        }
    }

    public static Set<String> keys(JsonNode model) {
        var keys = new LinkedHashSet<String>();
        for (var call : bindings(model)) {
            keys.add(call.path("key").asString(""));
            dependencies(call.path("formula"), keys);
        }
        return keys;
    }

    private static void dependencies(JsonNode formula, Set<String> keys) {
        keys.addAll(references(formula.path("expression").asString("")));
        for (var dependency : formula.path("dependencies")) {
            dependencies(dependency, keys);
        }
    }
}
