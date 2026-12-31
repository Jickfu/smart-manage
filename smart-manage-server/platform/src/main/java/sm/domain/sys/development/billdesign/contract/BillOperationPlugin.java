package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;

/**
 * 已部署的操作插件。实现无状态，每次调用只获得本次绑定允许的字段副本。
 * 校验或联动失败应抛出业务异常，外层操作负责回滚。只有写前事件可返回参数值变更。
 */
public interface BillOperationPlugin {
    record Parameter(String key, String name, List<String> types) {
    }

    record Invocation(String objectKey, int publishedVersion, String event, Long recordId, long orgId, long userId, Map<String, Object> arguments, Row row) {
        public Invocation(String objectKey, int publishedVersion, String event, Long recordId, long orgId, long userId, Map<String, Object> arguments) {
            this(objectKey, publishedVersion, event, recordId, orgId, userId, arguments, null);
        }
    }

    /** 新增行写入前无持久标识，序号只表示当前命令中的显示位置。 */
    record Row(String entityKey, Long id, int position) {
    }
    String key();

    String name();

    List<String> events();

    List<Parameter> parameters();

    /** 实现可显式声明版本用于部署核对。历史实现未声明时保持未知。 */
    default String implementationVersion() {
        return null;
    }

    /** 仅无写入和外部副作用的实现可显式开放。此声明只对写前加工和校验生效。 */
    default boolean supportsPreparation() {
        return false;
    }

    Map<String, Object> apply(Invocation invocation);
}
