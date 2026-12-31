package sm.domain.sys.development.formula.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import sm.domain.sys.development.formula.contract.FormulaDefinition;
import sm.domain.sys.development.formula.contract.FormulaFunction;
import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.formula.service.DefaultFormulaCatalog.checked;
import static sm.domain.sys.development.formula.service.FormulaChecks.check;

/**
 * 只解析形参、常量和带版本的纯函数。重复调用同一公式也计入预算，防止依赖展开后成倍放大。
 */
final class FormulaCompiler {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_.]*|-?[0-9]+(?:\\.[0-9]+)?|'[^'\\r\\n]*'");
    private final Map<String, FormulaFunction> deployed;
    private final Set<String> path = new HashSet<>();
    private final Map<String, FormulaDefinition> definitions = new HashMap<>();
    private int nodes;

    FormulaCompiler(Map<String, FormulaFunction> deployed) {
        this.deployed = deployed;
    }

    FormulaFunction compile(FormulaDefinition formula) {
        return compile(formula, 1);
    }

    private FormulaFunction compile(FormulaDefinition formula, int depth) {
        check(depth <= 8, "公式嵌套不能超过 8 层");
        var signature = formula.signature();
        FormulaChecks.signature(signature);
        check(signature.key().matches("custom\\.[a-z][a-z0-9_]{0,39}\\.v[1-9][0-9]{0,8}"), "自定义函数版本键无效");
        String expression = formula.expression();
        check(expression != null && !expression.isBlank() && expression.length() <= 1024, "请输入公式，最多 1024 个字符");
        check(path.add(signature.key()), "公式不能循环调用：" + signature.key());
        var parser = new Parser(formula);
        var evaluator = parser.parse(signature.returnType(), depth);
        parser.finish();
        check(formula.matchesDigest(), "公式快照已变化，请重新选择函数：" + signature.key());
        path.remove(signature.key());
        // 对完整子树限制深度后才比较定义。
        var prior = definitions.putIfAbsent(signature.key(), formula);
        check(prior == null || prior.equals(formula), "同一函数版本存在不同定义：" + signature.key());
        return checked(new FormulaFunction() {
            @Override
            public FormulaSignature signature() {
                return signature;
            }

            @Override
            public Object apply(List<Object> arguments) {
                return evaluator.apply(arguments);
            }
        });
    }

    private final class Parser {
        private final FormulaDefinition formula;
        private final String expression;
        private final Map<String, FormulaDefinition> dependencies = new HashMap<>();
        private final Set<String> used = new HashSet<>();
        private int offset;

        Parser(FormulaDefinition formula) {
            this.formula = formula;
            expression = formula.expression();
            check(formula.dependencies() != null && formula.dependencies().size() <= 16, "每个公式最多直接依赖 16 个在线公式");
            for (var dependency : formula.dependencies()) {
                check(dependency != null && dependency.key() != null && dependency.key().startsWith("custom.") && dependencies.putIfAbsent(dependency.key(), dependency) == null, "在线公式依赖无效或重复");
            }
        }

        Function<List<Object>, Object> parse(String expected, int depth) {
            check(depth <= 8 && ++nodes <= 128, "公式最多 8 层，展开后最多 128 项");
            skipSpaces();
            var matcher = TOKEN.matcher(expression).region(offset, expression.length());
            check(matcher.lookingAt(), location() + "请使用形参、常量或函数调用");
            String name = matcher.group();
            offset = matcher.end();
            skipSpaces();
            if (offset < expression.length() && expression.charAt(offset) == '(') {
                offset++;
                var function = resolve(name, depth);
                accepts(expected, function.signature().returnType());
                var parameters = function.signature().parameters();
                var values = new ArrayList<Function<List<Object>, Object>>();
                for (int index = 0; index < parameters.size(); index++) {
                    if (index > 0) {
                        expect(',');
                    }
                    values.add(parse(parameters.get(index).type(), depth + 1));
                }
                expect(')');
                return inputs -> function.apply(values.stream().map(value -> value.apply(inputs)).toList());
            }
            for (int index = 0; index < formula.parameters().size(); index++) {
                var parameter = formula.parameters().get(index);
                if (name.equals(parameter.key())) {
                    accepts(expected, parameter.type());
                    int position = index;
                    return inputs -> inputs.get(position);
                }
            }
            Object literal = constant(name, expected);
            return inputs -> literal;
        }

        private Object constant(String name, String expected) {
            Object value;
            if (name.startsWith("'")) {
                check(Set.of("TEXT", "DATE", "DATETIME").contains(expected), location() + "常量与参数类型不符");
                value = name.substring(1, name.length() - 1);
            } else if (name.matches("-?[0-9].*")) {
                check(Set.of("INTEGER", "DECIMAL").contains(expected), location() + "常量与参数类型不符");
                value = name;
            } else if ("true".equals(name) || "false".equals(name)) {
                value = Boolean.valueOf(name);
            } else {
                throw new BizException(ResultEnum.PARAM_ERROR, location() + "未声明的参数：" + name);
            }
            FormulaChecks.value(expected, value, location());
            return value;
        }

        private FormulaFunction resolve(String name, int depth) {
            var builtin = deployed.get(name);
            if (builtin != null) {
                return builtin;
            }
            var dependency = dependencies.get(name);
            check(dependency != null, location() + "函数未登记或缺少依赖：" + name);
            used.add(name);
            return compile(dependency, depth + 1);
        }

        private void accepts(String expected, String actual) {
            check(expected.equals(actual) || "INTEGER".equals(actual) && "DECIMAL".equals(expected), location() + "需要 " + expected + "，实际 " + actual);
        }

        private void expect(char symbol) {
            skipSpaces();
            check(offset < expression.length() && expression.charAt(offset) == symbol, location() + "应为 " + symbol);
            offset++;
        }

        private void skipSpaces() {
            while (offset < expression.length() && Character.isWhitespace(expression.charAt(offset))) {
                offset++;
            }
        }

        void finish() {
            skipSpaces();
            check(offset == expression.length(), location() + "存在未识别的内容");
            check(used.equals(dependencies.keySet()), "不能携带没有使用的公式依赖");
        }

        private String location() {
            return formula.name() + "第 " + (offset + 1) + " 个字符，";
        }
    }
}
