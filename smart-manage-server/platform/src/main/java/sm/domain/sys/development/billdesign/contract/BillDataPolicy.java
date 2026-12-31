package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.media.Schema;

/** 仅声明单据上的授权语义。具体授权由目标环境的角色及任职组织决定。 */
@Schema(description = "业务单据的行级授权声明")
public record BillDataPolicy(
        @Schema(description = "本人字段的稳定标识，省略时使用创建人") String selfField,
        @Schema(description = "参与角色范围解析的操作") List<String> actions) {
    /** 设计定义和业务命令使用小写操作，角色授权及范围解析共用数据库约定的大写操作标识。 */
    public static String scopeAction(String operation) {
        return operation.toUpperCase(Locale.ROOT);
    }

    public static Set<String> scopeActions(List<String> operations) {
        return operations.stream().map(BillDataPolicy::scopeAction).collect(Collectors.toUnmodifiableSet());
    }
}
