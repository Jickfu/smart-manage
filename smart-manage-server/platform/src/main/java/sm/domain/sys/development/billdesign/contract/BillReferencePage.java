package sm.domain.sys.development.billdesign.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;

/** 按单据计数的授权候选页，仅包含单号、名称和当前引用声明选取的属性。 */
public record BillReferencePage(long total, List<Item> records) {
    public BillReferencePage {
        records = List.copyOf(records);
    }

    public record Item(@JsonFormat(shape = JsonFormat.Shape.STRING) long id, String number, String name, Map<String, String> properties, @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean disabled) {
        public Item(long id, String number, String name, Map<String, String> properties) {
            this(id, number, name, properties, false);
        }

        public Item {
            // 已选择但没有填写的属性保留 null，不能在复制时丢掉空字段或转成字符串 "null"。
            properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        }

        public String value(String attribute) {
            return switch (attribute) {
                case "id" -> Long.toString(id);
                case "number" -> number;
                case "name" -> name;
                default -> properties.get(attribute);
            };
        }
    }
}
