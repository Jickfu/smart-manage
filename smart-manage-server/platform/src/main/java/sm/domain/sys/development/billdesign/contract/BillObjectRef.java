package sm.domain.sys.development.billdesign.contract;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 引用目标与允许投影的单头属性。绑定稳定标识，不通过业务名称、表名或列名寻址。 */
public record BillObjectRef(String objectKey, int version, String nameFieldId, List<Property> properties,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean leafOnly) {
    public BillObjectRef(String objectKey, int version, String nameFieldId, List<Property> properties) {
        this(objectKey, version, nameFieldId, properties, null);
    }

    public BillObjectRef {
        properties = properties == null ? List.of() : List.copyOf(properties);
    }

    /** 代码提供方精确绑定版本，设计对象发布时会保证历史字段兼容。 */
    public static boolean acceptsVersion(boolean code, int provided, int required) {
        return code ? provided == required : provided >= required;
    }

    /** 属性标识使用 field:字段标识 或公共摘要键，名称用于显示，类型由服务端与源单核对。 */
    public record Property(String id, String name, String type) {
    }
}
