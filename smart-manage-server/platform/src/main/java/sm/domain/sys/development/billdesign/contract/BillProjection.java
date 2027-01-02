package sm.domain.sys.development.billdesign.contract;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** 报表和纸面输出共用受控批量投影。报表传日期范围，单据打印传已选 ID。空集合不得解释为全选。 */
public interface BillProjection {
    int LIMIT = 5000;

    record Range(LocalDate start, LocalDate end, Set<String> statuses, List<Long> ids) {
        public boolean printing() {
            return ids != null;
        }
    }

    record Result(BillDescriptor descriptor, List<BillDocument> documents) {
    }

    /** 代码对象必须由提供方声明批量查询。设计对象由发布目录解析。 */
    boolean supports(BillDescriptor descriptor);

    /** 只显示提供方允许回显的引用，缺失引用授权时不得输出原始 ID。 */
    static String text(BillDocument.Data data, BillDescriptor.Field field) {
        var refs = data.references().get(field.key());
        if (refs != null) {
            if (refs.stream().anyMatch(item -> !item.available())) {
                throw new sm.system.exception.BizException(sm.system.response.ResultEnum.PERMISSION_ERROR, "部分引用不可见，请核对引用授权");
            }
            return refs.stream().map(item -> java.util.Objects.toString(item.name(), item.number())).collect(java.util.stream.Collectors.joining("、"));
        }
        var value = data.values().get(field.key());
        if (value == null || field.target() != null) {
            return null;
        }
        if (value instanceof List<?> values) {
            // 单选和多选使用同一套显示值。保留选择顺序，停用的历史选项也按发布标签展示。
            return values.stream().map(item -> displayValue(field, item)).collect(java.util.stream.Collectors.joining("、"));
        }
        return displayValue(field, value);
    }

    private static String displayValue(BillDescriptor.Field field, Object value) {
        return field.options().stream().filter(option -> option.value().equals(value)).map(BillDescriptor.Choice::label).findFirst().orElse(value.toString());
    }

    BillDescriptor authorize(String key, int version, Set<String> fields);

    Result load(String key, int version, Set<String> fields, Range range);
}
