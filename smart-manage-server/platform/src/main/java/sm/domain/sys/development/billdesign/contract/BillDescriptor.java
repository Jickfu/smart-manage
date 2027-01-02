package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.stream.Stream;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

/** 单据公开的业务结构。操作只表示提供方支持的能力，执行时必须按当前身份重新鉴权。 */
public record BillDescriptor(String objectKey, String name, int version, String definitionSource,
        List<Field> fields, List<Entry> entries, List<Operation> operations,
        @JsonInclude(JsonInclude.Include.NON_NULL) MasterDataSpec masterData) {
    public BillDescriptor(String objectKey, String name, int version, String definitionSource, List<Field> fields, List<Entry> entries, List<Operation> operations) {
        this(objectKey, name, version, definitionSource, fields, entries, operations, null);
    }

    @JsonProperty(value = "objectKind", access = JsonProperty.Access.READ_ONLY)
    public String objectKind() {
        return masterData == null ? "BILL" : "MASTER_DATA";
    }

    public BillDescriptor {
        fields = List.copyOf(fields);
        entries = List.copyOf(entries);
        operations = List.copyOf(operations);
    }

    public enum Operation {
        QUERY, READ, CREATE_DRAFT, REFERENCE, PREPARE_DRAFT, WORKFLOW, ROW_RECEIPT
    }

    /** 设计单据原生保留行回执。代码单据必须由相应提供方显式声明。 */
    public boolean supportsPushReceipt() {
        return masterData == null && (entries.isEmpty() || "METADATA".equals(definitionSource) || operations.contains(Operation.ROW_RECEIPT));
    }

    public record Entry(String id, String key, String name, List<Field> fields, @JsonInclude(JsonInclude.Include.NON_NULL) String parentEntryId,
            @JsonInclude(JsonInclude.Include.NON_NULL) String parentQuantityFieldId,
            @JsonInclude(JsonInclude.Include.NON_NULL) String quantityFieldId) {
        public Entry(String id, String key, String name, List<Field> fields, String parentEntryId) {
            this(id, key, name, fields, parentEntryId, null, null);
        }

        public Entry(String id, String key, String name, List<Field> fields) {
            this(id, key, name, fields, null);
        }

        public Entry {
            fields = List.copyOf(fields);
        }
    }

    /** accumulator 表示可按差额反写，与普通保存的 writable 独立。旧规则快照未声明时不授予反写能力。 */
    public record Field(String id, String key, String name, String type, String category, String target,
            List<Choice> options, boolean writable, boolean required, Integer maxLength, Integer precision, Integer scale, BillObjectRef objectRef, boolean defaulted, String filterFieldId, @JsonSetter(nulls = Nulls.AS_EMPTY) boolean accumulator) {
        public Field {
            options = List.copyOf(options);
        }

        public Field(String id, String key, String name, String type, String category, String target, List<Choice> options,
                boolean writable, boolean required, Integer maxLength, Integer precision, Integer scale, BillObjectRef objectRef) {
            this(id, key, name, type, category, target, options, writable, required, maxLength, precision, scale, objectRef, false, null);
        }

        public Field(String id, String key, String name, String type, String category, String target, List<Choice> options,
                boolean writable, boolean required, Integer maxLength, Integer precision, Integer scale, BillObjectRef objectRef, boolean defaulted) {
            this(id, key, name, type, category, target, options, writable, required, maxLength, precision, scale, objectRef, defaulted, null);
        }

        public Field(String id, String key, String name, String type, String category, String target, List<Choice> options,
                boolean writable, boolean required, Integer maxLength, Integer precision, Integer scale, BillObjectRef objectRef, boolean defaulted, String filterFieldId) {
            this(id, key, name, type, category, target, options, writable, required, maxLength, precision, scale, objectRef, defaulted, filterFieldId, false);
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
