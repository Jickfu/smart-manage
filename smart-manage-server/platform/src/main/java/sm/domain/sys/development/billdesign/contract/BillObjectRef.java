package sm.domain.sys.development.billdesign.contract;

import java.util.List;

/** 引用目标与允许投影的单头属性。绑定稳定标识，不通过业务名称、表名或列名寻址。 */
public record BillObjectRef(String objectKey, int version, String nameFieldId, List<Property> properties) {
    public BillObjectRef {
        properties = properties == null ? List.of() : List.copyOf(properties);
    }

    /** 属性标识使用 field:字段标识 或公共摘要键，名称用于显示，类型由服务端与源单核对。 */
    public record Property(String id, String name, String type) {
    }
}
