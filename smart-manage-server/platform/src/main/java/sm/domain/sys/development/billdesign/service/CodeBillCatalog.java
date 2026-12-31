package sm.domain.sys.development.billdesign.service;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDefinition;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillField;
import sm.domain.sys.development.billdesign.contract.BillReference;
import sm.domain.sys.development.billdesign.contract.CodeBillOperations;
import sm.domain.sys.development.billdesign.contract.CodeBillPreparation;
import sm.domain.sys.development.billdesign.contract.CodeBillProvider;
import sm.domain.sys.development.billdesign.contract.CodeBillReferences;
import sm.domain.sys.development.billdesign.contract.CodeBillRowReceipt;
import sm.domain.sys.development.billdesign.contract.CodeMasterDataProvider;
import sm.domain.sys.development.billdesign.contract.MasterDataSpec;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 结构与操作来自同一个提供方。只解析显式声明，不反射读取实体值或创建业务实例。 */
@Component
final class CodeBillCatalog {
    private static final Set<Class<?>> INTEGERS = Set.of(short.class, Short.class, int.class, Integer.class, long.class, Long.class);
    private record Registration(BillDescriptor descriptor, CodeBillProvider provider) {
    }
    private final Map<String, Registration> registrations;

    CodeBillCatalog(List<CodeBillProvider> providers) {
        var registered = new HashMap<String, Registration>();
        for (CodeBillProvider provider : providers) {
            BillDescriptor description = describe(provider);
            require(registered.putIfAbsent(description.objectKey(), new Registration(description, provider)) == null,
                    "重复登记单据对象：" + description.objectKey());
        }
        registrations = Map.copyOf(registered);
    }

    boolean contains(String objectKey) {
        return registrations.containsKey(objectKey);
    }

    List<BillDescriptor> inApplication(String application) {
        return registrations.values().stream().map(Registration::descriptor)
                .filter(item -> application == null || item.objectKey().startsWith(application + ".")).toList();
    }

    List<String> features() {
        return registrations.keySet().stream().map(key -> key.replace('.', '/')).toList();
    }

    Optional<BillDescriptor> find(String objectKey) {
        return Optional.ofNullable(registrations.get(objectKey)).map(Registration::descriptor);
    }

    CodeBillOperations operations(String key) {
        var registration = registrations.get(key);
        if (registration == null || !(registration.provider() instanceof CodeBillOperations operations)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "单据未开放业务操作");
        }
        return operations;
    }

    CodeMasterDataProvider masterProvider(String key) {
        if (registrations.get(key).provider() instanceof CodeMasterDataProvider provider) {
            return provider;
        }
        throw new BizException(ResultEnum.PERMISSION_ERROR, "该资料未开放引用");
    }

    CodeBillReferences references(String key) {
        if (operations(key) instanceof CodeBillReferences references) {
            return references;
        }
        throw new BizException(ResultEnum.PERMISSION_ERROR, "该单据未开放引用");
    }

    void requireAvailable(String objectKey) {
        if (contains(objectKey)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "单据编码已由代码定义占用");
        }
    }

    private static BillDescriptor describe(CodeBillProvider provider) {
        var type = provider.type();
        boolean supportsOperations = provider instanceof CodeBillOperations;
        BillDefinition definition = type == null ? null : type.getDeclaredAnnotation(BillDefinition.class);
        require(definition != null, "登记的单据类型必须声明 BillDefinition");
        String objectKey = definition.objectKey();
        // 已有资源编码包含 purchase-requisition 等连字符，登记原身份，不改写为另一套编码。
        require(objectKey.length() <= 120 && objectKey.matches("[a-z][a-z0-9_]{0,39}\\.[a-z][a-z0-9_]{0,39}\\.[a-z][a-z0-9]*(?:[-_][a-z0-9]+)*")
                && !definition.name().isBlank() && definition.version() > 0, "单据对象定义无效：" + objectKey);
        var ids = new HashSet<String>();
        var header = fields(type, ids, supportsOperations);
        var entries = new ArrayList<BillDescriptor.Entry>();
        var keys = new HashSet<String>();
        keys.add("head");
        for (var entry : definition.entries()) {
            require(!entry.name().isBlank() && identifier(entry.id(), ids) && key(entry.key(), keys), "单据分录声明无效：" + entry.key());
            entries.add(new BillDescriptor.Entry(entry.id(), entry.key(), entry.name(), fields(entry.type(), ids, supportsOperations)));
        }
        if (provider instanceof CodeMasterDataProvider master) {
            require(!supportsOperations && entries.isEmpty() && master.scope() != null, "代码资料只支持标准资料和引用查询：" + objectKey);
            require(header.stream().allMatch(field -> field.target() == null)
                    && header.stream().anyMatch(field -> "name".equals(field.key()) && "TEXT".equals(field.type())),
                    "代码资料须公开名称字段且不能包含关联对象：" + objectKey);
            var lookup = header.stream().filter(field -> !"name".equals(field.key())).map(BillDescriptor.Field::id).toList();
            require(lookup.size() <= 20, "代码资料最多可公开20个附加属性：" + objectKey);
            return new BillDescriptor(objectKey, definition.name(), definition.version(), "CODE", header, List.of(),
                    BillDescriptors.MASTER_OPERATIONS, new MasterDataSpec("FLAT", master.scope().name(), null, lookup));
        }
        var operations = new ArrayList<BillDescriptor.Operation>();
        if (supportsOperations) {
            operations.addAll(List.of(BillDescriptor.Operation.QUERY, BillDescriptor.Operation.READ, BillDescriptor.Operation.CREATE_DRAFT));
        }
        if (provider instanceof CodeBillReferences) {
            operations.add(BillDescriptor.Operation.REFERENCE);
        }
        if (provider instanceof CodeBillPreparation) {
            operations.add(BillDescriptor.Operation.PREPARE_DRAFT);
        }
        if (provider instanceof CodeBillRowReceipt) {
            require(!entries.isEmpty(), "仅主从单据需要登记分录写入回执：" + objectKey);
            operations.add(BillDescriptor.Operation.ROW_RECEIPT);
        }
        return new BillDescriptor(objectKey, definition.name(), definition.version(), "CODE", header, entries, operations);
    }

    private static boolean identifier(String id, Set<String> ids) {
        return id.matches("[a-zA-Z0-9_-]{1,80}") && BillChecks.safeKey(id) && ids.add(id);
    }

    private static boolean key(String key, Set<String> keys) {
        return key.matches("[a-z][a-zA-Z0-9]{0,29}") && BillChecks.safeKey(key) && !BillChecks.system(key) && keys.add(key);
    }

    private static List<BillDescriptor.Field> fields(Class<?> type, Set<String> ids, boolean supportsOperations) {
        var fields = new ArrayList<BillDescriptor.Field>();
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
            require(!field.name().isBlank() && identifier(field.id(), ids), "单据字段名称为空、标识无效或重复：" + field.id());
            require(key(key, keys), "单据业务字段键无效或重复：" + key);
            if (reference != null) {
                boolean basic = reference.type() == BillReference.Kind.BASIC;
                require((member.getType() == Long.class || member.getType() == long.class)
                        && (basic ? !reference.category().isBlank() : reference.category().isEmpty()), "引用字段类型或分类编码无效：" + key);
            }
            String target = reference == null ? null : reference.type().name();
            String category = reference == null || reference.category().isEmpty() ? null : reference.category();
            String kind = target == null ? scalarType(member) : target;
            var choices = choices(field, kind);
            require(field.maxLength() == 0 || "TEXT".equals(kind) && field.maxLength() > 0, "文本长度无效：" + key);
            require(field.precision() == 0 && field.scale() == 0 ||
                    "DECIMAL".equals(kind) && field.precision() > 0 && field.scale() >= 0 && field.scale() <= field.precision(), "小数精度无效：" + key);
            fields.add(new BillDescriptor.Field(field.id(), key, field.name(), choices.isEmpty() ? kind : "ENUM", category, target,
                    choices, supportsOperations && field.writable(), field.required(), field.maxLength() > 0 ? field.maxLength() : null,
                    field.precision() > 0 ? field.precision() : null, field.precision() > 0 ? field.scale() : null, null));
        }
        require(!fields.isEmpty(), "单据未声明任何业务字段：" + type.getSimpleName());
        return fields;
    }

    private static List<BillDescriptor.Choice> choices(BillField field, String kind) {
        var codes = field.options();
        var labels = field.optionLabels();
        require((codes.length == 0 || "TEXT".equals(kind)) && (labels.length == 0 || labels.length == codes.length),
                "枚举字段类型或选项不匹配：" + field.name());
        var unique = new HashSet<String>();
        var choices = new ArrayList<BillDescriptor.Choice>();
        for (int index = 0; index < codes.length; index++) {
            String label = labels.length == 0 ? codes[index] : labels[index];
            require(!codes[index].isBlank() && unique.add(codes[index]) && !label.isBlank(), "枚举编码重复或名称为空：" + field.name());
            choices.add(new BillDescriptor.Choice(codes[index], label, false));
        }
        return choices;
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
        if (type == LocalDateTime.class) {
            return "DATETIME";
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
