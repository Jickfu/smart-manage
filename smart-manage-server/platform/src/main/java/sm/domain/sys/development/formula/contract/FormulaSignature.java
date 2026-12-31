package sm.domain.sys.development.formula.contract;

import java.util.List;

/** 设计器读取的函数签名，参数次序参与版本契约。函数只接受标量，任一实参为空时返回空值。 */
public record FormulaSignature(String key, String name, String group, String description, String kind, List<Parameter> parameters, String returnType, FormulaDefinition formula) {
    public record Parameter(String key, String name, String type) {
    }
}
