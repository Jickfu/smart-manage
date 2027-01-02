package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 独立授权的暂存单操作。只接收声明的参数副本，根据当前数据返回变更。
 * 处理器不得自行持久化或产生外部副作用，宿主统一锁定、校验并保存。行为变化必须登记新版本。
 */
public interface BillActionHandler {
    record Definition(String key, String name, List<BillOperationPlugin.Parameter> parameters, Set<String> writable) {
        public Definition {
            parameters = List.copyOf(parameters);
            writable = Set.copyOf(writable);
        }
    }

    record Context(String objectKey, int publishedVersion, String command, long id, int version, long orgId, long userId, Map<String, Object> arguments) {
    }

    Definition definition();

    /** 仅无副作用的计算允许参加操作预览，既有扩展须显式声明。 */
    default boolean supportsPreparation() {
        return false;
    }

    Map<String, Object> apply(Context context);
}
