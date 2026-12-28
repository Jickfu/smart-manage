package sm.domain.sys.base.billdesign.contract;

import java.util.List;

/** 单据公开的结构描述，不含 Java 类型、实例、物理绑定和数据访问方法。 */
public record BillDescriptor(String objectKey, String name, int version, String definitionSource, List<Field> fields) {
    public BillDescriptor {
        fields = List.copyOf(fields);
    }

    public record Field(String id, String key, String name, String type, String category) {
    }
}
