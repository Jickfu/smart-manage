package sm.domain.sys.development.formula.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.domain.sys.development.formula.contract.FormulaDefinition;
import sm.domain.sys.development.formula.contract.FormulaFunction;
import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

import static sm.domain.sys.development.formula.service.FormulaChecks.check;

@Component
public class DefaultFormulaCatalog implements FormulaCatalog {
    private final Map<String, FormulaFunction> deployed;

    public DefaultFormulaCatalog() {
        this(List.of());
    }

    @Autowired
    public DefaultFormulaCatalog(List<FormulaFunction> extensions) {
        Map<String, FormulaFunction> functions = new LinkedHashMap<>();
        Stream.concat(BuiltinFunctions.list().stream(), extensions.stream()).forEach(function -> {
            var item = function.signature();
            FormulaChecks.signature(item);
            check(item.kind() != null && Set.of("JAVA", "SCRIPT", "BUILTIN").contains(item.kind()) && !item.key().startsWith("custom.") && item.formula() == null, "部署函数声明无效");
            check(functions.putIfAbsent(item.key(), checked(function)) == null, "函数键重复：" + item.key());
        });
        deployed = Collections.unmodifiableMap(functions);
    }

    @Override
    public List<FormulaSignature> list() {
        return deployed.values().stream().map(FormulaFunction::signature).toList();
    }

    @Override
    public FormulaFunction compile(String key, FormulaDefinition formula) {
        check(key != null, "请选择函数");
        if (formula == null) {
            var function = deployed.get(key);
            check(function != null, "函数未登记或版本已失效：" + key);
            return function;
        }
        check(key.equals(formula.key()), "函数版本键与公式快照不符");
        return new FormulaCompiler(deployed).compile(formula);
    }

    @Override
    public boolean matches(FormulaSignature signature, Object actual, Object expected) {
        String type = signature.returnType();
        FormulaChecks.value(type, expected, "期望值");
        if (actual == null || expected == null) {
            return actual == expected;
        }
        // 数值与日期时间通过文本无损传输，末尾零及省略秒数不影响业务值。
        return switch (type) {
            case "INTEGER", "DECIMAL" -> new BigDecimal((String) actual).compareTo(new BigDecimal((String) expected)) == 0;
            case "DATETIME" -> BusinessTime.parse((String) actual).equals(BusinessTime.parse((String) expected));
            default -> Objects.equals(actual, expected);
        };
    }

    static FormulaFunction checked(FormulaFunction function) {
        var signature = function.signature();
        return new FormulaFunction() {
            @Override
            public FormulaSignature signature() {
                return signature;
            }

            @Override
            public Object apply(List<Object> arguments) {
                if (!FormulaChecks.arguments(signature, arguments)) {
                    return null;
                }
                try {
                    // 沿用已部署函数的 ISO 输入协议，不改变普通文本中的空格。
                    var inputs = new ArrayList<>(arguments);
                    for (int index = 0; index < inputs.size(); index++) {
                        if ("DATETIME".equals(signature.parameters().get(index).type())) {
                            inputs.set(index, ((String) inputs.get(index)).replace(' ', 'T'));
                        }
                    }
                    Object result = function.apply(List.copyOf(inputs));
                    FormulaChecks.value(signature.returnType(), result, signature.name());
                    return result;
                } catch (BizException failure) {
                    throw failure;
                } catch (RuntimeException failure) {
                    // 不向调用方暴露部署代码异常中携带的业务参数。
                    throw new BizException(ResultEnum.PARAM_ERROR, "函数执行失败：" + signature.name());
                }
            }
        };
    }
}
