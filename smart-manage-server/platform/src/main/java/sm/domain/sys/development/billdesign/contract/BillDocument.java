package sm.domain.sys.development.billdesign.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonFormat;

/** 已授权的整单快照。字段按业务键访问，集合按业务顺序排列，不含物理绑定、审批信息和附件凭据。 */
public record BillDocument(BillPage.Item header, Data head, Map<String, List<Row>> entries) {
    public BillDocument {
        entries = immutableLists(entries);
    }

    public record Row(long id, Data data, Long parentRowId) {
        public Row(long id, Data data) {
            this(id, data, null);
        }
    }

    /** 已授权的引用按提供方回显。历史引用失效时仅保留原 ID，编码与名称为空。 */
    public record Reference(@JsonFormat(shape = JsonFormat.Shape.STRING) long id, String number, String name, Map<String, String> properties) {
        public Reference {
            properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        }

        public Reference(long id, String number, String name) {
            this(id, number, name, Map.of());
        }

        /** 仅保留历史标识时未获得授权投影，不能将其作为可读引用参与条件和取值。 */
        public boolean available() {
            return number != null || name != null;
        }
    }

    public record Data(Map<String, Object> values, Map<String, List<Reference>> references) {
        public Data {
            values = immutableValues(values);
            references = immutableLists(references);
        }
    }

    static <T> Map<String, List<T>> immutableLists(Map<String, List<T>> items) {
        return items.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
    }

    // 必须区分字段缺省与显式清空。数值、日期和引用 ID 使用无损文本，布尔和有序多选保留原类型。
    static Map<String, Object> immutableValues(Map<String, Object> values) {
        var snapshot = new LinkedHashMap<String, Object>();
        values.forEach((key, value) -> {
            if (key == null || value != null && !(value instanceof String || value instanceof Boolean ||
                    value instanceof List<?> options && options.stream().allMatch(String.class::isInstance))) {
                throw new IllegalArgumentException("单据字段必须使用业务键和受支持的单值或多选值");
            }
            snapshot.put(key, value instanceof List<?> options ? List.copyOf(options) : value);
        });
        return Collections.unmodifiableMap(snapshot);
    }
}
