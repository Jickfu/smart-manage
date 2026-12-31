package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Control;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.common.DesignApplications;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 设计器和导入包走同一校验路径，业务键、物理列及控件标识各自独立。 */
final class BillChecks {
    static final String NUMBER_PATTERN = DesignApplications.NUMBER_PATTERN;
    private static final Set<String> SYSTEM = Set.of("id", "version", "number", "bizdate", "billstatus", "orgid", "parentid", "sort", "createtime", "updatetime", "createuser", "updateuser", "constructor", "prototype", "tostring", "tolocalestring", "valueof", "hasownproperty", "isprototypeof", "propertyisenumerable");
    static final List<String> TYPES = List.of("TEXT", "INTEGER", "DECIMAL", "BOOLEAN", "DATE", "BASIC", "USER", "ORG", "ENUM", "MULTI_ENUM", "REFERENCE", "MULTI_REFERENCE");
    private BillChecks() {
    }

    static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    static void current(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "单据或设计版本已变化，请刷新后重试");
        }
    }

    static void requireContext(String key, int version) {
        requireContext(key);
        check(version > 0, "请提供定义版本");
    }

    static void requireContext(String key) {
        // 查询也持有发布版本的共享锁，PostgreSQL 只读事务不能承担此操作。
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("业务对象操作须在调用方的可写事务中执行");
        }
        check(key != null && !key.isBlank(), "请提供对象键");
    }

    static String[] parts(String key) {
        check(designKey(key), "对象键需采用领域.应用.单据编码，单据编码不能使用保留名称");
        return key.split("\\.");
    }

    static boolean designKey(String key) {
        if (key == null || key.length() > 120 || !key.matches(NUMBER_PATTERN + "\\." + NUMBER_PATTERN + "\\.[a-z][a-z0-9_]{0,29}")) {
            return false;
        }
        String number = key.substring(key.lastIndexOf('.') + 1);
        return number.matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*") && !Set.of("home", "edit", "constructor", "prototype").contains(number);
    }

    // 业务键及插件参数也会用作浏览器表单路径，禁止与 Object.prototype 重名。
    static boolean safeKey(String key) {
        return key != null && !Set.of("__proto__", "constructor", "prototype", "toString", "toLocaleString", "valueOf", "hasOwnProperty", "isPrototypeOf", "propertyIsEnumerable", "__defineGetter__", "__defineSetter__", "__lookupGetter__", "__lookupSetter__").contains(key);
    }

    private static void unique(String id, Set<String> identifiers) {
        check(safeKey(id) && id.matches("[A-Za-z0-9_-]{1,80}") && identifiers.add(id), "标识无效或重复");
    }

    private static boolean name(String text) {
        return text != null && !text.isBlank() && text.length() <= 100 && !text.contains("\0");
    }

    private static void businessKey(String key, Set<String> keys) {
        check(key != null && key.matches("[a-z][a-zA-Z0-9]{0,29}") && !system(key) && keys.add(key), "业务字段或分录编码无效、重复或与系统字段冲突");
    }

    static boolean system(String key) {
        return SYSTEM.contains(key.replace("_", "").toLowerCase(java.util.Locale.ROOT));
    }

    private static void physical(String identifier, Set<String> identifiers) {
        check(identifier != null && identifier.matches("[a-z][a-z0-9_]{0,49}") && !system(identifier) && identifiers.add(identifier), "物理表或列名无效、重复或与系统列冲突");
    }

    private static void range(Integer number, int min, int max, String label) {
        check(number == null || number >= min && number <= max, label + "应在" + min + "至" + max + "之间");
    }

    static void draft(BillDefinitionForm model) {
        validate(model, false);
    }

    private static void validate(BillDefinitionForm model, boolean complete) {
        check(model != null && name(model.name()), "请填写单据名称（最多100字）");
        parts(model.objectKey());
        check(model.entities() != null && !model.entities().isEmpty() && model.entities().size() <= 9 && model.layout() != null && model.listFields() != null && model.operations() != null && model.plugins() != null && model.plugins().size() <= 64, "请检查单据结构，最多允许8个分录、64个插件");
        // 未完成的草稿允许字段暂未上屏，但保存后必须仍能打开并继续编辑。
        var ids = new HashSet<String>();
        var details = new HashSet<String>();
        var owners = new HashMap<String, String>();
        for (var entity : model.entities()) {
            check(entity != null && entity.fields() != null && entity.fields().size() <= 100, "每个实体最多允许100个字段");
            unique(entity.id(), ids);
            check(safeKey(entity.key()) && entity.tableName() != null && entity.name() != null, "实体信息不完整");
            details.add(entity.id());
            for (var field : entity.fields()) {
                check(field != null && safeKey(field.key()) && field.name() != null && field.column() != null && field.type() != null && TYPES.contains(field.type()), "字段信息不完整或类型未知");
                BillFieldChecks.draft(field);
                unique(field.id(), ids);
                owners.put(field.id(), entity.id());
            }
        }
        var head = model.entities().getFirst();
        check("head".equals(head.key()) && "Flex".equals(model.layout().type()), "单据必须有主实体和根容器");
        Set<String> header = new HashSet<>(head.fields().stream().map(Field::id).toList());
        check(new HashSet<>(model.listFields()).size() == model.listFields().size() && header.containsAll(model.listFields()), "列表只能引用不重复的单头字段");
        BillListChecks.validate(model, complete);
        BillNumbers.validate(model);
        BillAttachments.validate(model);
        BillDataPolicies.validate(model);
        var protectedFields = model.sourceLockedFields();
        if (protectedFields != null) {
            check(!model.hasMasterData() && new HashSet<>(protectedFields).size() == protectedFields.size() && header.containsAll(protectedFields), "下推保护只能选择不重复的单据头字段");
            check(head.fields().stream().filter(field -> protectedFields.contains(field.id())).allMatch(BillFieldChecks::acceptsDraftValue), "下推保护不能选择合计、只读或隐藏字段");
        }
        if (model.hasMasterData()) {
            MasterDataChecks.validate(model, complete);
        } else {
            check(model.operations().contains("save") && model.operations().stream().allMatch(item -> item != null && Set.of("save", "submit", "delete").contains(item)) && new HashSet<>(model.operations()).size() == model.operations().size(), "请保留保存操作并核对其他操作");
        }
        for (var plugin : model.plugins()) {
            check(plugin != null && plugin.enabled() != null && safeKey(plugin.key()) && plugin.event() != null && plugin.bindings() != null
                    && (plugin.event().matches("(form|list|save|submit|delete)\\.[a-zA-Z][a-zA-Z0-9_]*")
                            || model.hasMasterData() && BillPlugins.STATE_EVENTS.contains(plugin.event())),
                    "插件配置不完整");
            unique(plugin.id(), ids);
            String owner = BillUiEvents.owner(model, plugin, owners, details);
            check(plugin.bindings().keySet().stream().allMatch(BillChecks::safeKey), "插件参数名无效");
            if (plugin.entityId() != null) {
                check((plugin.event().startsWith("save.") || plugin.event().startsWith("submit.")) && plugin.triggerId() == null
                        && !head.id().equals(plugin.entityId()) && details.contains(plugin.entityId()), "分录服务插件须绑定保存或提交操作和有效分录");
                owner = plugin.entityId();
            }
            for (var fieldId : plugin.bindings().values()) {
                check(owner.equals(owners.get(fieldId)), "插件参数必须绑定触发字段所在实体的字段");
            }
        }
        BillActions.structure(model);
        BillRulePlan.structure(model);
        details.remove(head.id());
        var tree = new Layout(ids, head.id(), details, owners, ids.size());
        structure(model.layout(), 0, tree, null);
        check(!complete || owners.isEmpty(), "有字段尚未放入编辑布局");
    }

    /** 全树共享稳定标识，每个分录和字段只能绑定一次。 */
    private record Layout(Set<String> ids, String head, Set<String> details, Map<String, String> owners, int initialSize) {
    }

    private static void structure(Control node, int depth, Layout tree, String owner) {
        check(node != null && depth < 12 && tree.ids().size() - tree.initialSize() < 1500, "控件嵌套最多12层，最多1500个节点");
        unique(node.id(), tree.ids());
        check(node.type() != null && Set.of("Flex", "Card", "FieldPanel", "EntryTable", "Field").contains(node.type()), "未知控件");
        check(!"Card".equals(node.type()) || depth == 1, "卡片只能放在页面根容器内");
        check(!Boolean.TRUE.equals(node.defaultCollapsed()) || "Card".equals(node.type()) && Boolean.TRUE.equals(node.collapsible()), "只有可折叠卡片支持默认收起");
        var input = node.input();
        if (input != null) {
            check("Field".equals(node.type()), "仅字段支持输入设置");
            check(input.help() == null || input.help().length() <= 300, "帮助信息最多300字");
            check((input.prefix() == null || input.prefix().length() <= 20) && (input.suffix() == null || input.suffix().length() <= 20), "前后缀最多20字");
            check(input.presentation() == null || Set.of("select", "inline", "checkbox", "switch").contains(input.presentation()), "输入控件样式无效");
            check(input.step() == null || input.step().matches("[0-9]{1,18}(\\.[0-9]{1,8})?") && new java.math.BigDecimal(input.step()).signum() > 0, "增减步长应为正数");
            range(input.rows(), 1, 20, "文本行数");
        }
        range(node.valueFontSize(), 12, 32, "值字号");
        check(node.valueAlign() == null || Set.of("left", "center", "right").contains(node.valueAlign()), "值对齐方式无效");
        check((node.valueBackground() == null || node.valueBackground().matches("#[a-fA-F0-9]{6}")) && (node.valueColor() == null || node.valueColor().matches("#[a-fA-F0-9]{6}")), "值颜色格式不正确");
        range(node.width(), 60, 1600, "宽度");
        range(node.fontSize(), 12, 32, "字号");
        range(node.gap(), 0, 40, "间距");
        range(node.grow(), 0, 12, "伸缩权重");
        check(node.color() == null || node.color().matches("#[a-fA-F0-9]{6}"), "颜色请输入六位十六进制色值");
        check((node.direction() == null || Set.of("row", "column").contains(node.direction())) && (node.align() == null || Set.of("start", "center", "end", "stretch").contains(node.align())) && (node.justify() == null || Set.of("start", "center", "end", "space-between").contains(node.justify())), "布局方向或对齐方式无效");
        check((node.maxColumns() == null || Set.of(1, 2, 4).contains(node.maxColumns())) && (node.columnSpan() == null || Set.of(2, 3).contains(node.columnSpan())), "布局列数无效");
        if (owner != null) {
            check("Field".equals(node.type()) && node.entityId() == null && (node.children() == null || node.children().isEmpty()) && tree.owners().remove(node.fieldId(), owner), "字段重复、没有绑定或所属实体不正确");
            return;
        }
        check(!"Field".equals(node.type()) && node.fieldId() == null && node.children() != null, "字段须放入字段面板或分录表格，容器须有子节点列表");
        String childOwner = null;
        if ("EntryTable".equals(node.type())) {
            check(tree.details().remove(node.entityId()), "分录绑定失效或重复");
            childOwner = node.entityId();
        } else {
            check(node.entityId() == null, "只有分录表格可以绑定分录");
            if ("FieldPanel".equals(node.type())) {
                childOwner = tree.head();
            }
        }
        for (var child : node.children()) {
            structure(child, depth + 1, tree, childOwner);
        }
    }

    static void publish(BillDefinitionForm model) {
        validate(model, true);
        String prefix = "t_" + parts(model.objectKey())[0] + "_";
        var tables = new HashSet<String>();
        var entityKeys = new HashSet<String>();
        for (var entity : model.entities()) {
            businessKey(entity.key(), entityKeys);
            physical(entity.tableName(), tables);
            check(name(entity.name()) && entity.tableName().startsWith(prefix) && entity.tableName().length() > prefix.length(), "实体须有名称，表名须以" + prefix + "开头");
            check(!entity.fields().isEmpty(), "实体“" + entity.name() + "”还没有字段");
            var keys = new HashSet<String>();
            var columns = new HashSet<String>();
            for (var field : entity.fields()) {
                businessKey(field.key(), keys);
                physical(field.column(), columns);
                check(name(field.name()), "字段名称不合法");
                range(field.maxLength(), 1, 4000, "文本长度");
                range(field.precision(), 1, 18, "总精度");
                range(field.scale(), 0, 8, "小数位数");
                if ("DECIMAL".equals(field.type())) {
                    check((field.precision() == null ? 16 : field.precision()) >= (field.scale() == null ? 2 : field.scale()), "金额小数位不能超过总精度");
                }
            }
        }
        BillFieldChecks.publish(model);
        if (model.workflowEnabled()) {
            check(model.operations().contains("submit"), "启用审批时必须保留提交操作");
            BillWorkflowFields.validate(model);
        }
    }
}
