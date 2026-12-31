package sm.domain.sys.development.formula.contract;

import java.util.List;

/** 发布、试算和正式运行均通过同一目录绑定。运行时不读取现场公式草稿。 */
public interface FormulaCatalog {
    List<FormulaSignature> list();

    FormulaFunction compile(String key, FormulaDefinition formula);

    /** 按函数返回类型比较试算结果与期望值，不改变实际结果的展示精度。 */
    boolean matches(FormulaSignature signature, Object actual, Object expected);

    default FormulaSignature require(String key, FormulaDefinition formula) {
        return compile(key, formula).signature();
    }

    default FormulaSignature require(String key) {
        return require(key, null);
    }

    default Object evaluate(String key, FormulaDefinition formula, List<Object> arguments) {
        return compile(key, formula).apply(arguments);
    }

    default Object evaluate(String key, List<Object> arguments) {
        return evaluate(key, null, arguments);
    }
}
