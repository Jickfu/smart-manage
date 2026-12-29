package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.stream.Stream;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 单据公开的业务结构。操作只表示提供方支持的能力，执行时必须按当前身份重新鉴权。 */
public record BillDescriptor(String objectKey, String name, int version, String definitionSource,
        List<Field> fields, List<Entry> entries, List<Operation> operations) {
    public BillDescriptor {
        fields = List.copyOf(fields);
        entries = List.copyOf(entries);
        operations = List.copyOf(operations);
    }

    public enum Operation {
        QUERY, READ, CREATE_DRAFT, REFERENCE
    }

    public record Entry(String id, String key, String name, List<Field> fields) {
        public Entry {
            fields = List.copyOf(fields);
        }
    }

    public record Field(String id, String key, String name, String type, String category, String target,
            List<Choice> options, boolean writable, boolean required, Integer maxLength, Integer precision, Integer scale, BillObjectRef objectRef) {
        public Field {
            options = List.copyOf(options);
        }

        /** 单据引用只增加设计者选中的单层属性，禁止递归遍历。 */
        @JsonProperty("referenceProperties")
        public List<String> referenceProperties() {
            if (target == null) {
                return List.of();
            }
            var common = List.of("id", "number", "name");
            return objectRef == null ? common : Stream.concat(common.stream(), objectRef.properties().stream().map(BillObjectRef.Property::id)).toList();
        }
    }

    public record Choice(String value, String label, boolean disabled) {
    }
}
