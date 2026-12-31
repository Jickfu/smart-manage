package sm.domain.sys.development.formula.contract;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;

/** 与宿主版本一起冻结的声明式公式。依赖只带引用到的在线公式，部署函数按版本键解析。 */
public record FormulaDefinition(String key, String name, String description, List<Parameter> parameters, String returnType, String expression, List<FormulaDefinition> dependencies, String digest) {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public FormulaDefinition(String key, String name, String description, List<Parameter> parameters, String returnType, String expression, List<FormulaDefinition> dependencies) {
        this(key, name, description, parameters, returnType, expression, dependencies, identity(key, name, description, parameters, returnType, expression, dependencies));
    }

    /** 摘要区分不同环境中同键但内容不同的版本。子依赖须先独立校验，摘要不代表执行授权。 */
    private static String identity(String key, String name, String description, List<Parameter> parameters, String returnType, String expression, List<FormulaDefinition> dependencies) {
        var input = new Object[]{key, name, description, parameters, returnType, expression, dependencies.stream().map(FormulaDefinition::digest).toList()};
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(input)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    public boolean matchesDigest() {
        return identity(key, name, description, parameters, returnType, expression, dependencies).equals(digest);
    }

    public FormulaSignature signature() {
        return new FormulaSignature(key, name, "在线公式", description, "FORMULA", parameters, returnType, this);
    }
}
