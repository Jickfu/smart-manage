package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import sm.domain.sys.development.billdesign.contract.BillActionHandler;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.model.form.BillActionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillActionResultVO.Change;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 设计器中的按钮只声明位置和操作。自定义处理器独立授权并在已锁定的暂存单上执行。 */
final class BillActions {
    private static final Map<String, Set<String>> POSITIONS = Map.of(
            "save", Set.of("edit"), "submit", Set.of("edit"), "validate", Set.of("edit"),
            "delete", Set.of("list", "row"), "enable", Set.of("list", "row"), "disable", Set.of("list", "row"),
            "custom", Set.of("edit", "list", "row"));
    private static final Set<String> ICONS = Set.of("save", "check", "edit", "sync", "delete", "play");
    private final Map<String, BillActionHandler> handlers;

    BillActions(List<BillActionHandler> providers) {
        var registered = new LinkedHashMap<String, BillActionHandler>();
        Stream.concat(Stream.concat(Stream.of(new NormalizeText()), BillActionServices.assignments()), providers.stream()).forEach(handler -> {
            var item = handler.definition();
            var names = new HashSet<String>();
            if (item.key() == null || !item.key().matches("[a-zA-Z][a-zA-Z0-9_.]{0,60}\\.v[1-9][0-9]{0,6}")
                    || BillRemainingPlan.KEY.equals(item.key()) || item.name() == null || item.name().isBlank() || item.writable().isEmpty()
                    || item.parameters().stream().anyMatch(parameter -> !BillChecks.safeKey(parameter.key()) || parameter.key().isBlank()
                            || !names.add(parameter.key()) || parameter.types().isEmpty() || !BillChecks.TYPES.containsAll(parameter.types()))
                    || !names.containsAll(item.writable()) || registered.putIfAbsent(item.key(), handler) != null) {
                throw new IllegalArgumentException("自定义操作声明不合法或版本重复：" + item.key());
            }
        });
        handlers = Collections.unmodifiableMap(registered);
    }

    List<BillCatalogVO.Command> catalog() {
        var catalog = handlers.values().stream().map(handler -> {
            var item = handler.definition();
            return new BillCatalogVO.Command(item.key(), item.name(), item.parameters().stream()
                    .map(parameter -> new BillCatalogVO.Parameter(parameter.key(), parameter.name(), parameter.types())).toList(),
                    item.writable().stream().sorted().toList(), BillActionServices.events(handler), handler.supportsPreparation());
        }).toList();
        return Stream.concat(catalog.stream(), Stream.of(BillRemainingPlan.COMMAND)).toList();
    }

    static List<BillActionForm> custom(BillDefinitionForm model) {
        return model == null || model.commands() == null ? List.of() : model.commands().stream().filter(BillActionForm::custom).toList();
    }

    static void structure(BillDefinitionForm model) {
        if (model.commands() == null) {
            return;
        }
        check(model.commands().size() <= 32, "每个业务对象最多配置32个操作入口");
        var keys = new HashSet<String>();
        var placements = new HashSet<String>();
        var fields = model.entities().getFirst().fields().stream().map(Field::id).collect(Collectors.toSet());
        for (var item : model.commands()) {
            check(item != null && item.id() != null && item.id().matches("[a-z][a-z0-9_]{0,29}") && BillChecks.safeKey(item.id()) && keys.add(item.id()),
                    "操作编码须以小写字母开头，使用小写字母、数字、下划线且不能重复");
            check(item.name() != null && !item.name().isBlank() && item.name().length() <= 40 && item.enabled() != null
                    && (item.icon() == null || ICONS.contains(item.icon())), "请核对操作名称、启用状态和图标");
            check(item.operation() != null && POSITIONS.containsKey(item.operation()) && item.positions() != null && !item.positions().isEmpty()
                    && item.positions().stream().allMatch(position -> position != null && POSITIONS.get(item.operation()).contains(position))
                    && new HashSet<>(item.positions()).size() == item.positions().size(), "操作与按钮位置不匹配");
            if (item.custom()) {
                check(!POSITIONS.containsKey(item.id()) && !"print".equals(item.id()), "自定义操作编码不能与标准操作重名");
                if (item.enabledWhen() != null) {
                    BillFieldChecks.condition(model.entities().getFirst(), item.name(), item.enabledWhen());
                    if (item.positions().contains("list") || item.positions().contains("row")) {
                        String fieldId = item.enabledWhen().fieldId();
                        boolean listed = model.listView() == null ? model.listFields().contains(fieldId) : model.listView().columns().stream().anyMatch(column -> fieldId.equals(column.path()));
                        check(listed, "请先将操作条件字段加入列表：" + item.name());
                    }
                }
                check(!model.hasMasterData() && item.handler() != null && item.handler().length() <= 80 && item.bindings() != null
                        && item.bindings().size() <= 100 && item.bindings().keySet().stream().allMatch(BillChecks::safeKey)
                        && item.bindings().values().stream().allMatch(java.util.Objects::nonNull)
                        && (BillRemainingPlan.KEY.equals(item.handler()) || fields.containsAll(item.bindings().values())), "自定义操作须绑定已登记的处理器和有效字段");
                check(item.batchMode() == null || item.positions().contains("list") && Set.of("EACH", "GROUP").contains(item.batchMode()), "批量方式须绑定列表工具栏");
                if (BillRemainingPlan.KEY.equals(item.handler())) {
                    BillRemainingPlan.bind(model, item);
                }
                BillActionServices.structure(item);
            } else {
                check(!item.extended(), "标准按钮不能设置自定义操作的服务或反馈");
                check(item.positions().stream().allMatch(position -> placements.add(item.operation() + ":" + position)), "同一位置不能重复绑定标准操作");
                check(("validate".equals(item.operation()) || model.operations().contains(item.operation())) && item.handler() == null && item.bindings() == null && item.enabledWhen() == null, "标准按钮须使用已启用的操作，不能绑定处理器");
            }
        }
    }

    void validate(BillDefinitionForm model) {
        var commands = custom(model);
        if (commands.isEmpty()) {
            return;
        }
        var fields = model.entities().getFirst().fields().stream().collect(Collectors.toMap(Field::id, Function.identity()));
        for (var item : commands) {
            if (BillRemainingPlan.KEY.equals(item.handler())) {
                BillRemainingPlan.bind(model, item);
                BillActionServices.validate(model, item, Set.of(item.bindings().get("allocated"), item.bindings().get("targetDate")), handlers);
                continue;
            }
            var handler = handlers.get(item.handler());
            check(handler != null && !BillActionServices.stepOnly(handler), "自定义操作处理器未部署：" + item.handler());
            var definition = handler.definition();
            check(item.bindings().size() == definition.parameters().size(), "请完整配置操作参数：" + item.name());
            var targets = new HashSet<String>();
            for (var parameter : definition.parameters()) {
                var field = fields.get(item.bindings().get(parameter.key()));
                check(field != null && parameter.types().contains(field.type()), item.name() + "的参数类型无效：" + parameter.name());
                if (definition.writable().contains(parameter.key())) {
                    check(targets.add(field.id()) && !BillRulePlan.calculated(model, field.id()) && BillFieldChecks.acceptsDraftValue(field)
                            && (model.dataPolicy() == null || !field.id().equals(model.dataPolicy().selfField())), "不可回填受保护或重复的字段：" + field.name());
                }
            }
            BillActionServices.validate(model, item, targets, handlers);
        }
    }

    /** 入口与执行共用绑定清单，不能给用户展示有操作权限却无参数读写权限的命令。 */
    boolean allowed(BillActionForm command, BillFieldAccess fields) {
        if (!command.custom()) {
            return true;
        }
        var handler = handlers.get(command.handler());
        boolean plans = BillRemainingPlan.KEY.equals(command.handler());
        return (plans || handler != null) && BillActionServices.allowed(command, fields) && (command.enabledWhen() == null || fields.readable(command.enabledWhen().fieldId()))
                && command.bindings().values().stream().allMatch(fields::readable)
                && (plans ? BillRemainingPlan.COMMAND.writable().stream() : handler.definition().writable().stream()).map(command.bindings()::get).allMatch(fields::writable);
    }

    BillSaveForm apply(Access access, BillRecordVO record, BillActionForm command, List<String> locked) {
        return prepare(access, record, command, locked, null, false).form();
    }

    record Prepared(BillSaveForm form, List<Change> changes) {
    }

    Prepared prepare(Access access, BillRecordVO record, BillActionForm command, List<String> locked, BillReferences references, boolean preview) {
        validate(access.model());
        check(allowed(command, access.fields()), "缺少自定义操作所需的字段权限");
        // 永远用已锁定记录的值判断，列表及编辑页的状态都不是授权依据。
        check(command.enabledWhen() == null || BillRowRules.matches(access.model().entities().getFirst(), record.values(), command.enabledWhen()),
                "当前记录不符合操作可用条件：" + command.name());
        var handler = handlers.get(command.handler());
        boolean plans = BillRemainingPlan.KEY.equals(command.handler());
        check(!preview || plans || handler.supportsPreparation(), "此处理器不能参加预览");
        var changes = new ArrayList<Change>();
        var values = new LinkedHashMap<>(record.values());
        var rows = new LinkedHashMap<String, List<BillSaveForm.Row>>();
        for (var section : access.model().entities().subList(1, access.model().entities().size())) {
            rows.put(section.key(), record.entries().get(section.key()).stream().map(row -> new BillSaveForm.Row(row.id(), new LinkedHashMap<>(row.values()), null, null, row.parentRowId(), null)).toList());
        }
        var form = new BillSaveForm(access.model().objectKey(), access.version(), access.orgId(), record.id(), record.version(), record.bizDate(), values, rows);
        long start = System.nanoTime();
        boolean returned = false;
        try {
            if (plans) {
                BillRemainingPlan.bind(access.model(), command).append(access, form, locked, changes);
            } else {
                processHeader(access, record, command, locked, handler, values, changes);
            }
            returned = true;
        } finally {
            if (!preview) {
                // 主处理器和后续服务分别计时，后续步骤失败不能覆盖主处理器的真实回调结果。
                BillExecution.phase("command.execute", command.handler(), "command:" + command.id(), System.nanoTime() - start, returned);
            }
        }
        BillActionServices.execute(access, command, form, locked, handlers, references, changes, preview);
        // 内部命令也走统一保存路径，受限值由保存器按持锁原行恢复。
        for (var section : access.model().entities()) {
            var protectedKeys = section.fields().stream().filter(field -> !access.fields().writable(field.id())).map(Field::key).toList();
            if ("head".equals(section.key())) {
                values.keySet().removeAll(protectedKeys);
            } else {
                rows.get(section.key()).forEach(row -> row.values().keySet().removeAll(protectedKeys));
            }
        }
        return new Prepared(form, List.copyOf(changes));
    }

    private void processHeader(Access access, BillRecordVO record, BillActionForm command, List<String> locked, BillActionHandler handler, Map<String, Object> values, List<Change> log) {
        var fields = access.model().entities().getFirst().fields().stream().collect(Collectors.toMap(Field::id, Function.identity()));
        var arguments = new HashMap<String, Object>();
        command.bindings().forEach((name, fieldId) -> {
            var value = record.values().get(fields.get(fieldId).key());
            arguments.put(name, value instanceof List<?> items ? List.copyOf(items) : value);
        });
        var context = new BillActionHandler.Context(access.model().objectKey(), access.version(), command.id(), record.id(), record.version(),
                access.orgId(), access.userId(), Collections.unmodifiableMap(arguments));
        var changes = handler.apply(context);
        check(changes != null && handler.definition().writable().containsAll(changes.keySet()), "自定义操作返回了未授权参数");
        changes.forEach((name, value) -> {
            var field = fields.get(command.bindings().get(name));
            check(!locked.contains(field.id()), "自定义操作不能改写下推保护字段：" + field.name());
            var rules = field.rules();
            var head = access.model().entities().getFirst();
            check(rules == null || !BillRowRules.matches(head, record.values(), rules.readOnlyWhen())
                    && (rules.visibleWhen() == null || BillRowRules.matches(head, record.values(), rules.visibleWhen())), "操作目标当前不可编辑：" + field.name());
            check(value == null || BillValues.valid(field, value), "自定义操作返回字段类型或长度不正确：" + field.name());
            if (!java.util.Objects.equals(values.put(field.key(), value), value)) {
                log.add(new Change(head.name(), null, null, field.name(), value, false));
            }
        });
    }

    /** 内置处理器只整理已绑定文本，便于没有安装可选领域的环境直接使用。 */
    private static final class NormalizeText implements BillActionHandler {
        @Override
        public Definition definition() {
            return new Definition("normalizeText.v1", "整理文本空白", List.of(new BillOperationPlugin.Parameter("text", "文本字段", List.of("TEXT"))), Set.of("text"));
        }

        @Override
        public boolean supportsPreparation() {
            return true;
        }

        @Override
        public Map<String, Object> apply(Context context) {
            var value = context.arguments().get("text");
            return value instanceof String text ? Map.of("text", text.strip().replaceAll("\\h+", " ")) : Map.of();
        }
    }
}
