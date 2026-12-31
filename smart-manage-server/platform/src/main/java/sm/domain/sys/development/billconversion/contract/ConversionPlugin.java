package sm.domain.sys.development.billconversion.contract;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 由部署方登记的无状态转换插件。参数名只解析到已绑定的单头字段，值为只读副本。
 * 转换前可通过业务异常拒绝，映射后只能返回声明可写的参数。修改行为须登记新的版本键。
 */
public interface ConversionPlugin {
    enum Stage {
        BEFORE, AFTER, AFTER_LINK
    }

    record Definition(String key, String name, Stage stage, Map<String, String> parameters, Set<String> writes, boolean safe) {
        public Definition {
            parameters = Map.copyOf(parameters);
            writes = Set.copyOf(writes);
            if (!key.matches("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*\\.v[1-9][0-9]*") || stage == null
                    || name.isBlank() || !parameters.keySet().containsAll(writes) || stage != Stage.AFTER && !writes.isEmpty() || stage == Stage.AFTER_LINK && safe) {
                throw new IllegalArgumentException("转换插件声明无效");
            }
        }
    }

    /** 只取单头字段的绑定契约，诊断历史版本时无需恢复或访问运行时对象。 */
    record Field(String id, String type, boolean reference, boolean writable) {
    }

    static boolean accepts(Map<String, String> parameters, Collection<String> writes, Map<String, String> bindings, Collection<Field> fields) {
        return parameters.keySet().equals(bindings.keySet())
                && writes.stream().map(bindings::get).distinct().count() == writes.size()
                && parameters.entrySet().stream().allMatch(parameter -> fields.stream().anyMatch(field -> field.id().equals(bindings.get(parameter.getKey()))
                        && field.type().equals(parameter.getValue()) && !field.reference()
                        && (!writes.contains(parameter.getKey()) || field.writable())));
    }

    /** 此时目标与上下游已写入，但仍在外层事务内。禁止发送外部通知。 */
    interface AfterLink extends ConversionPlugin {
        void linked(Receipt receipt, Map<String, Object> arguments);

        @Override
        default Map<String, Object> apply(Map<String, Object> arguments) {
            throw new IllegalStateException("写后扩展只能在关联登记完成后调用");
        }
    }

    record Link(String sourceEntryId, long sourceRowId, String targetEntryId, long targetRowId) {
    }

    record Receipt(long pushId, long ruleId, int version, long orgId, long userId, String sourceKey, long sourceId,
            String targetKey, long targetId, List<Link> links, Map<String, BigDecimal> contributions) {
        public Receipt {
            links = List.copyOf(links);
            contributions = Map.copyOf(contributions);
        }
    }

    Definition definition();

    default String kind() {
        return "JAVA";
    }

    Map<String, Object> apply(Map<String, Object> arguments);
}
