package sm.domain.sys.development.billdesign.contract;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** 代码单据的目录和审批配置共用字段注解中的选项，不重复维护编码和显示名。 */
public final class CodeBillChoices {
    private CodeBillChoices() {
    }

    /** 业务方按稳定字段标识取选项，仅读取当前类显式标注的元数据。 */
    public static List<BillDescriptor.Choice> forField(Class<?> entity, String fieldId) {
        for (var member : entity.getDeclaredFields()) {
            var field = member.getDeclaredAnnotation(BillField.class);
            if (field != null && field.id().equals(fieldId) && member.getType() == String.class && field.options().length > 0) {
                return from(field);
            }
        }
        throw new IllegalArgumentException("未声明单据枚举字段：" + fieldId);
    }

    public static List<BillDescriptor.Choice> from(BillField field) {
        var codes = field.options();
        var labels = field.optionLabels();
        if (labels.length != 0 && labels.length != codes.length) {
            throw new IllegalArgumentException("枚举字段类型或选项不匹配：" + field.name());
        }
        var unique = new HashSet<String>();
        var choices = new ArrayList<BillDescriptor.Choice>();
        for (int index = 0; index < codes.length; index++) {
            String label = labels.length == 0 ? codes[index] : labels[index];
            if (codes[index].isBlank() || !unique.add(codes[index]) || label.isBlank()) {
                throw new IllegalArgumentException("枚举编码重复或名称为空：" + field.name());
            }
            choices.add(new BillDescriptor.Choice(codes[index], label, false));
        }
        return List.copyOf(choices);
    }
}
