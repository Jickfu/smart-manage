package sm.domain.sys.base.billdesign.service;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.billdesign.contract.BillDefinition;
import sm.domain.sys.base.billdesign.contract.BillDescriptor;
import sm.domain.sys.base.billdesign.contract.BillField;
import sm.domain.sys.base.billdesign.contract.BillReference;
import sm.domain.sys.base.billdesign.contract.CodeBillProvider;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 显式注册的强类型对象目录，仅解析字段声明，不读取实体值或创建实例。 */
@Component
final class CodeBillCatalog {
    private static final Set<Class<?>> INTEGERS = Set.of(short.class, Short.class, int.class, Integer.class, long.class, Long.class);
    private final Map<String, BillDescriptor> descriptions;

    CodeBillCatalog(List<CodeBillProvider> providers) {
        var registered = new HashMap<String, BillDescriptor>();
        for (CodeBillProvider provider : providers) {
            BillDescriptor description = describe(provider.type());
            require(registered.putIfAbsent(description.objectKey(), description) == null,
                    "重复登记单据对象：" + description.objectKey());
        }
        descriptions = Map.copyOf(registered);
    }

    boolean contains(String objectKey) {
        return descriptions.containsKey(objectKey);
    }

    Optional<BillDescriptor> find(String objectKey) {
        return Optional.ofNullable(descriptions.get(objectKey));
    }

    void requireAvailable(String objectKey) {
        if (contains(objectKey)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "单据编码已由代码定义占用");
        }
    }

    private static BillDescriptor describe(Class<?> type) {
        BillDefinition definition = type == null ? null : type.getDeclaredAnnotation(BillDefinition.class);
        require(definition != null, "登记的单据类型必须声明 BillDefinition");
        String objectKey = definition.objectKey();
        // 已有资源编码包含 purchase-requisition 等连字符，登记原身份，不改写为另一套编码。
        require(objectKey.length() <= 120 && objectKey.matches("[a-z][a-z0-9_]{0,39}\\.[a-z][a-z0-9_]{0,39}\\.[a-z][a-z0-9]*(?:[-_][a-z0-9]+)*")
                && !definition.name().isBlank() && definition.version() > 0, "单据对象定义无效：" + objectKey);
        var fields = new ArrayList<BillDescriptor.Field>();
        var ids = new HashSet<String>();
        var keys = new HashSet<String>();
        // 仅登记本类显式标注的字段，父类审计信息、普通持久化列或访问器不会自动公开。
        for (Field member : type.getDeclaredFields()) {
            BillField field = member.getDeclaredAnnotation(BillField.class);
            BillReference reference = member.getDeclaredAnnotation(BillReference.class);
            if (field == null) {
                require(reference == null, "引用必须同时声明 BillField：" + member.getName());
                continue;
            }
            require(!Modifier.isStatic(member.getModifiers()) && !member.isSynthetic(), "只能声明实例字段：" + member.getName());
            String key = field.key().isEmpty() ? member.getName() : field.key();
            require(!field.name().isBlank() && field.id().matches("[a-zA-Z0-9_-]{1,80}") && BillChecks.safeKey(field.id())
                    && ids.add(field.id()), "单据字段名称为空、标识无效或重复：" + field.id());
            require(key.matches("[a-z][a-zA-Z0-9]{0,29}") && BillChecks.safeKey(key) && keys.add(key), "单据业务字段键无效或重复：" + key);
            if (reference == null) {
                fields.add(new BillDescriptor.Field(field.id(), key, field.name(), scalarType(member), null));
            } else {
                boolean basic = reference.type() == BillReference.Kind.BASIC;
                require((member.getType() == Long.class || member.getType() == long.class)
                        && (basic ? !reference.category().isBlank() : reference.category().isEmpty()), "引用字段类型或分类编码无效：" + key);
                fields.add(new BillDescriptor.Field(field.id(), key, field.name(), reference.type().name(), basic ? reference.category() : null));
            }
        }
        require(!fields.isEmpty(), "单据未声明任何业务字段：" + objectKey);
        return new BillDescriptor(objectKey, definition.name(), definition.version(), "CODE", fields);
    }

    private static String scalarType(Field field) {
        Class<?> type = field.getType();
        if (type == String.class) {
            return "TEXT";
        }
        if (INTEGERS.contains(type)) {
            return "INTEGER";
        }
        if (type == BigDecimal.class) {
            return "DECIMAL";
        }
        if (type == LocalDate.class) {
            return "DATE";
        }
        if (type == boolean.class || type == Boolean.class) {
            return "BOOLEAN";
        }
        throw new IllegalArgumentException("单据字段类型无法映射：" + field.getName());
    }

    private static void require(boolean valid, String reason) {
        if (!valid) {
            throw new IllegalArgumentException(reason);
        }
    }
}
