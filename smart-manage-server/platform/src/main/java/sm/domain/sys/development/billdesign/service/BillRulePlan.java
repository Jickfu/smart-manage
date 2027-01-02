package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm.Test;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm.Value;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 发布和业务写入共用的规则计划。只沿声明的字段边读取，按依赖顺序计算，每条规则对同一行最多执行一次。 */
final class BillRulePlan {
    private static final Set<String> SCALARS = Set.of("TEXT", "INTEGER", "DECIMAL", "BOOLEAN", "DATE", "DATETIME");
    private static final Set<String> NUMBERS = Set.of("INTEGER", "DECIMAL");
    private static final Set<String> ACTIONS = Set.of("ASSIGN", "REQUIRED", "CHECK", "HIDE", "LOCK");
    private static final Set<String> COMPARISONS = Set.of("EQ", "NE", "EMPTY", "NOT_EMPTY", "GT", "GE", "LT", "LE");
    private final List<Column> ordered = new ArrayList<>();
    private final boolean computed;
    private final List<Guard> guards = new ArrayList<>();
    private final Map<String, Column> columns = new LinkedHashMap<>();
    private final Map<String, Set<String>> dependencies = new HashMap<>();
    private final Map<String, Step> writers = new HashMap<>();
    private final FormulaCatalog functions;
    private int nodes;
    private final Set<String> referenceFields = new HashSet<>();
    private final Set<String> referencedByRule = new HashSet<>();
    private final Map<String, BillReferences.Projection> projections = new HashMap<>();

    private record Column(Section section, Field field) {
        boolean head() {
            return "head".equals(section.key());
        }

        Object read(Frame frame) {
            if (head()) {
                return frame.command().values().get(field.key());
            }
            if (section.id().equals(frame.section().parentEntryId())) {
                // 父字段只沿已验证的行键读取，父子行排序、业务键同名均不影响结果。
                return frame.command().entries().get(section.key()).stream().filter(parent -> BillEntryLinks.belongs(frame.row(), parent))
                        .findFirst().orElseThrow().values().get(field.key());
            }
            return frame.values().get(field.key());
        }
    }

    private record Frame(BillSaveForm command, Section section, BillSaveForm.Row row, Map<String, Object> values, Long rowId, String location) {
    }

    private record Step(Column target, String name, Function<Frame, Object> calculate) {
    }

    private record Guard(Column target, BillRuleForm rule, Predicate<Frame> matches) {
    }

    static void structure(BillDefinitionForm model) {
        if (model.rules() == null) {
            return;
        }
        check(model.rules().size() <= 64, "业务规则最多64条");
        var ids = new HashSet<String>();
        for (var rule : model.rules()) {
            check(rule != null && BillChecks.safeKey(rule.id()) && rule.id().matches("[a-zA-Z0-9_-]{1,80}") && ids.add(rule.id())
                    && rule.name() != null && !rule.name().isBlank() && rule.name().length() <= 100 && rule.enabled() != null && rule.targetId() != null
                    && rule.action() != null && ACTIONS.contains(rule.action()) && ("ALL".equals(rule.match()) || "ANY".equals(rule.match()))
                    && rule.conditions() != null && rule.conditions().size() <= 20 && rule.conditions().stream().allMatch(test -> test != null && test.fieldId() != null
                            && test.operator() != null && COMPARISONS.contains(test.operator()))
                    && (rule.message() == null || rule.message().length() <= 300), "请核对业务规则名称、动作和条件");
        }
    }

    static boolean calculated(BillDefinitionForm model, String id) {
        return model.rules() != null && model.rules().stream().anyMatch(rule -> Boolean.TRUE.equals(rule.enabled()) && "ASSIGN".equals(rule.action()) && id.equals(rule.targetId()));
    }

    BillRulePlan(BillDefinitionForm model, FormulaCatalog functions) {
        this.functions = functions;
        this.computed = BillSelectionPlan.extended(model) || model.rules() != null && model.rules().stream().anyMatch(rule -> rule != null && Boolean.TRUE.equals(rule.enabled()) && "ASSIGN".equals(rule.action()));
        if (!computed && (model.rules() == null || model.rules().isEmpty())) {
            return;
        }
        structure(model);
        for (var section : model.entities()) {
            for (var field : section.fields()) {
                columns.put(field.id(), new Column(section, field));
                dependencies.put(field.id(), new HashSet<>());
            }
        }
        for (var target : columns.values()) {
            var field = target.field();
            var settings = field.rules();
            if (settings == null) {
                continue;
            }
            var edges = dependencies.get(field.id());
            edges.addAll(BillSelectionPlan.sources(settings.selection()));
            if (settings.defaultFieldId() != null) {
                edges.add(settings.defaultFieldId());
            }
            if (settings.filter() != null && settings.filter().fieldId() != null) {
                edges.add(settings.filter().fieldId());
            }
            if (settings.visibleWhen() != null) {
                edges.add(settings.visibleWhen().fieldId());
            }
            if (settings.readOnlyWhen() != null) {
                edges.add(settings.readOnlyWhen().fieldId());
            }
            if (settings.sumFieldId() != null) {
                var source = column(settings.sumFieldId());
                edges.add(source.field().id());
                writers.put(field.id(), new Step(target, field.name(), frame -> sum(frame, source)));
            }
        }
        for (var rule : model.rules() == null ? List.<BillRuleForm>of() : model.rules()) {
            // 停用的规则仍需核对字段和函数签名，但不能引入运行时的引用访问。
            referencedByRule.clear();
            bind(model, rule);
            if (rule.enabled()) {
                referenceFields.addAll(referencedByRule);
            }
        }
        var visited = new HashSet<String>();
        for (var id : columns.keySet()) {
            visit(id, visited, new LinkedHashSet<>());
        }
    }

    private void visit(String id, Set<String> visited, Set<String> path) {
        if (visited.contains(id)) {
            return;
        }
        if (!path.add(id)) {
            var trace = path.stream().map(key -> column(key).field().name()).collect(Collectors.joining(" → "));
            throw new BizException(ResultEnum.PARAM_ERROR, "业务规则存在循环依赖：" + trace + " → " + column(id).field().name());
        }
        for (var source : dependencies.get(id)) {
            visit(source, visited, path);
        }
        path.remove(id);
        visited.add(id);
        var node = column(id);
        if (writers.containsKey(id) || referenceFields.contains(id) || computed && node.field().rules() != null) {
            ordered.add(node);
        }
    }

    private Column column(String id) {
        var result = columns.get(id);
        check(result != null, "业务规则引用的字段已失效：" + id);
        return result;
    }

    private Column source(Column target, String id) {
        var source = column(id);
        check(source.head() || source.section() == target.section() || source.section().id().equals(target.section().parentEntryId()), "只能直接读取单头、父行或当前行字段，读取下级分录须指定汇总方式");
        return source;
    }

    private void bind(BillDefinitionForm model, BillRuleForm rule) {
        Column target = column(rule.targetId());
        Field field = target.field();
        var reads = new HashSet<String>();
        var tests = rule.conditions().stream().map(test -> condition(test, target, reads)).toList();
        Predicate<Frame> matches = frame -> tests.isEmpty() || ("ALL".equals(rule.match()) ? tests.stream().allMatch(test -> test.test(frame)) : tests.stream().anyMatch(test -> test.test(frame)));
        boolean operation = "REQUIRED".equals(rule.action()) || "CHECK".equals(rule.action());
        check(operation || rule.stage() == null, "仅校验或必填规则可以指定校验时机");
        if ("ASSIGN".equals(rule.action())) {
            check(!tests.isEmpty() || rule.whenFalse() == null, "无条件计算不支持否则取值");
            check(!rule.enabled() || field.rules() == null || !"REFERENCE".equals(field.rules().defaultSource()), field.name() + "不能同时配置引用带入和自动计算");
            check(SCALARS.contains(field.type()) && BillFieldChecks.acceptsDraftValue(field)
                    && (field.rules() == null || field.rules().visibleWhen() == null && field.rules().readOnlyWhen() == null)
                    && !field.equals(BillDataPolicies.owner(model))
                    && (model.sourceLockedFields() == null || !model.sourceLockedFields().contains(field.id())), "计算规则只能写入未冻结的普通可写字段：" + field.name());
            var yes = expression(target, rule.whenTrue(), field.type(), reads, 0);
            var no = tests.isEmpty() ? null : expression(target, rule.whenFalse(), field.type(), reads, 0);
            if (rule.enabled()) {
                check(!writers.containsKey(field.id()), "同一字段只能启用一个计算来源：" + field.name());
                writers.put(field.id(), new Step(target, rule.name(), frame -> matches.test(frame) ? yes.apply(frame) : no.apply(frame)));
                dependencies.get(field.id()).addAll(reads);
            }
            return;
        }
        check(rule.whenTrue() == null && rule.whenFalse() == null, "非计算规则不能设置取值");
        if (operation) {
            check("SAVE".equals(rule.stage()) || "SUBMIT".equals(rule.stage()) && model.operations().contains("submit"), "请核对规则校验时机");
            check(!"CHECK".equals(rule.action()) || !tests.isEmpty() && rule.message() != null && !rule.message().isBlank(), "校验规则须设置触发条件和错误信息");
        } else if (rule.enabled()) {
            check(!calculated(model, field.id()) && BillFieldChecks.acceptsDraftValue(field) && !field.equals(BillDataPolicies.owner(model))
                    && (field.rules() == null || !"REFERENCE".equals(field.rules().defaultSource())), "隐藏或锁定规则不能绑定派生、归属或引用带出字段");
            dependencies.get(field.id()).addAll(reads);
        }
        if (rule.enabled()) {
            guards.add(new Guard(target, rule, matches));
        }
    }

    private String sourceType(Column source, String property) {
        if (property == null) {
            return source.field().type();
        }
        var field = source.field();
        var type = BillObjectRefChecks.propertyType(field, property);
        check(type != null && !BillFieldChecks.multiple(field), "只能读取单选引用的公开属性：" + field.name());
        referencedByRule.add(field.id());
        return "ENUM".equals(type) ? "TEXT" : type;
    }

    private Object read(Frame frame, Column column, String property, String type) {
        if (property == null) {
            return column.read(frame);
        }
        var value = projections.get(column.field().id()).property(column.field(), column.read(frame), property);
        if (value == null || !"BOOLEAN".equals(type)) {
            return value;
        }
        check("true".equals(value) || "false".equals(value), "引用的布尔值无效");
        return Boolean.valueOf(value);
    }

    private Predicate<Frame> condition(Test test, Column target, Set<String> reads) {
        var left = source(target, test.fieldId());
        reads.add(test.fieldId());
        var type = sourceType(left, test.property());
        boolean empty = "EMPTY".equals(test.operator()) || "NOT_EMPTY".equals(test.operator());
        if (empty) {
            check(test.otherId() == null && test.literal() == null, "空值判断不能设置比较值");
            return frame -> matches(test, left.field(), type, read(frame, left, test.property(), type), null);
        }
        var field = left.field();
        Column right = test.otherId() == null ? null : source(target, test.otherId());
        if (right == null) {
            check(test.property() != null ? validLiteral(type, test.literal()) : (SCALARS.contains(field.type()) || "ENUM".equals(field.type())) && BillValues.valid(field, test.literal()), "条件比较值类型不正确：" + field.name());
        } else {
            reads.add(test.otherId());
            check(test.literal() == null && (test.property() == null ? BillFieldChecks.sameKind(field, right.field()) : type.equals(right.field().type())), "条件比较字段类型不一致");
        }
        boolean equal = "EQ".equals(test.operator()) || "NE".equals(test.operator());
        check(equal || NUMBERS.contains(type) || "DATE".equals(type) || "DATETIME".equals(type), "只有数值、日期和日期时间可比较大小");
        return frame -> matches(test, field, type, read(frame, left, test.property(), type), right == null ? test.literal() : right.read(frame));
    }

    /** 已校验类型的条件由运行时和升级预检共用，特别是金额比较不能依赖小数尾零。 */
    static boolean matches(Test test, Field field, String type, Object first, Object second) {
        if ("EMPTY".equals(test.operator()) || "NOT_EMPTY".equals(test.operator())) {
            return BillValues.empty(first) == "EMPTY".equals(test.operator());
        }
        if ("EQ".equals(test.operator()) || "NE".equals(test.operator())) {
            var same = (NUMBERS.contains(type) || "DATETIME".equals(type)) && first != null && second != null
                    ? BillValues.compare(type, (String) first, (String) second) == 0
                    : BillRowRules.equal(field, first, second);
            return same == "EQ".equals(test.operator());
        }
        if (BillValues.empty(first) || BillValues.empty(second)) {
            return false;
        }
        int compared = BillValues.compare(type, (String) first, (String) second);
        return switch (test.operator()) {
            case "GT" -> compared > 0;
            case "GE" -> compared >= 0;
            case "LT" -> compared < 0;
            default -> compared <= 0;
        };
    }

    private Function<Frame, Object> expression(Column target, Value value, String type, Set<String> reads, int depth) {
        check(value != null && value.kind() != null && ++nodes <= 512 && depth <= 6, "请检查取值，规则最多512个取值节点、6层函数");
        check(value.property() == null || "FIELD".equals(value.kind()), "仅字段取值可以读取引用属性");
        if ("FUNCTION".equals(value.kind())) {
            check(value.key() != null && value.arguments() != null && value.literal() == null && value.fieldId() == null, "请配置函数参数");
            var function = functions.compile(value.key(), value.formula());
            var signature = function.signature();
            check(type.equals(signature.returnType()) && value.arguments().size() == signature.parameters().size(), "请核对函数返回类型和参数数量");
            var arguments = new ArrayList<Function<Frame, Object>>();
            for (int index = 0; index < value.arguments().size(); index++) {
                arguments.add(expression(target, value.arguments().get(index), signature.parameters().get(index).type(), reads, depth + 1));
            }
            return frame -> function.apply(arguments.stream().map(argument -> argument.apply(frame)).toList());
        }
        check(value.key() == null && value.formula() == null && value.arguments() == null, "非函数取值不能携带函数配置");
        if ("LITERAL".equals(value.kind())) {
            check(value.fieldId() == null && (value.literal() == null || validLiteral(type, value.literal())), "固定值类型不匹配");
            return frame -> value.literal();
        }
        check(value.literal() == null, "字段取值不能携带固定值");
        var operand = column(value.fieldId());
        reads.add(value.fieldId());
        boolean count = "COUNT".equals(value.kind());
        check(count ? "INTEGER".equals(type) : type.equals(sourceType(operand, value.property())), "来源与目标类型不匹配：" + operand.field().name());
        if ("FIELD".equals(value.kind())) {
            var source = source(target, value.fieldId());
            return frame -> read(frame, source, value.property(), type);
        }
        check(!operand.head() && (target.head() || target.section().id().equals(operand.section().parentEntryId())), "单头可汇总明细，父行仅可汇总所属子行");
        return switch (value.kind()) {
            case "COUNT" -> frame -> Integer.toString(rows(frame, operand).size());
            case "FIRST" -> frame -> rows(frame, operand).isEmpty() ? null : rows(frame, operand).getFirst().values().get(operand.field().key());
            case "SUM" -> {
                check(NUMBERS.contains(type), "合计仅支持数字");
                yield frame -> sum(frame, operand);
            }
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "无法识别的规则取值");
        };
    }

    static boolean validLiteral(String type, Object value) {
        if ("BOOLEAN".equals(type)) {
            return value instanceof Boolean;
        }
        if (!(value instanceof String text) || text.length() > 4000 || text.contains("\0")) {
            return false;
        }
        return switch (type) {
            case "INTEGER" -> text.matches("-?[0-9]{1,32}");
            case "DECIMAL" -> text.matches("-?[0-9]{1,32}(?:\\.[0-9]{1,18})?");
            case "DATE", "DATETIME" -> {
                try {
                    yield "DATETIME".equals(type) ? BusinessTime.parse(text).getNano() == 0 : java.time.LocalDate.parse(text).getYear() > 0;
                } catch (java.time.DateTimeException invalid) {
                    yield false;
                }
            }
            default -> "TEXT".equals(type);
        };
    }

    private static List<BillSaveForm.Row> rows(Frame frame, Column source) {
        var rows = frame.command().entries().get(source.section().key());
        return frame.row() == null ? rows : rows.stream().filter(child -> BillEntryLinks.belongs(child, frame.row())).toList();
    }

    private static String sum(Frame frame, Column source) {
        return BillValues.sum(rows(frame, source), source.field());
    }

    private static void each(BillSaveForm command, Column target, Consumer<Frame> action) {
        if (target.head()) {
            action.accept(new Frame(command, target.section(), null, command.values(), command.id(), target.field().name()));
            return;
        }
        var rows = command.entries().get(target.section().key());
        for (int index = 0; index < rows.size(); index++) {
            var row = rows.get(index);
            action.accept(new Frame(command, target.section(), row, row.values(), row.id(), target.section().name() + "第" + (index + 1) + "行 / " + target.field().name()));
        }
    }

    private static Map<Long, Map<String, Object>> originals(BillRecordVO previous, Column target) {
        return previous == null || target.head()
                ? Map.of()
                : previous.entries().get(target.section().key()).stream()
                        .collect(Collectors.toMap(BillRecordVO.Row::id, BillRecordVO.Row::values));
    }

    enum Phase {
        FORM_INPUT, AFTER_PLUGIN
    }

    void calculate(BillDefinitionForm model, BillSaveForm command, BillReferences references, BillRecordVO previous, BillRowRules.Context context, Phase phase) {
        // 每轮只缓存当前已核验的引用。同一字段所有明细批量查询，写前插件调整后按新输入重新解析。
        projections.clear();
        for (var column : ordered) {
            var field = column.field();
            var step = writers.get(field.id());
            if (step != null) {
                each(command, column, frame -> assign(step, frame));
            } else if (phase == Phase.FORM_INPUT && computed && field.rules() != null) {
                // 只在接收表单时补默认值、还原隐藏输入和校验只读。插件已按可写绑定检查，重算不得覆盖其合法加工结果。
                var original = originals(previous, column);
                each(command, column, frame -> {
                    var prior = column.head() && previous != null ? previous.values() : frame.rowId() == null ? null : original.get(frame.rowId());
                    var rules = field.rules();
                    if (!frame.values().containsKey(field.key()) && "REFERENCE".equals(rules.defaultSource())) {
                        var source = column(rules.defaultFieldId());
                        var projection = projections.computeIfAbsent(source.field().id(), key -> references.resolve(model, command, command.expectedOrgId(), Set.of(key)));
                        frame.values().put(field.key(), BillRowRules.carried(field, projection.property(source.field(), source.read(frame), rules.referenceProperty())));
                    }
                    BillRowRules.settle(column.section(), field, frame.values(), prior, context);
                });
            }
            if (referenceFields.contains(field.id())) {
                projections.put(field.id(), references.resolve(model, command, command.expectedOrgId(), Set.of(field.id())));
            }
        }
    }

    private static void assign(Step step, Frame frame) {
        var field = step.target().field();
        try {
            Object value = BillRowRules.normal(field, step.calculate().apply(frame));
            check(value == null || BillValues.valid(field, value), "计算结果类型、长度或精度不符合定义");
            frame.values().put(field.key(), value);
        } catch (BizException failure) {
            if (failure.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
                throw failure;
            }
            throw new BizException(ResultEnum.PARAM_ERROR, frame.location() + " / " + step.name() + "：" + failure.getMsg());
        }
    }

    void verify(BillSaveForm command, BillRecordVO previous, BillRowRules.Context context, List<String> freezing) {
        Set<String> frozen = Set.copyOf(freezing);
        for (var guard : guards) {
            var rule = guard.rule();
            var target = guard.target();
            if (!context.submit() && "SUBMIT".equals(rule.stage())) {
                // 下推时提前检查冻结字段必填，以及完全由冻结值触发、无法通过补录解除的单头校验。
                boolean protectedRequired = "REQUIRED".equals(rule.action()) && frozen.contains(rule.targetId());
                boolean blocked = !frozen.isEmpty() && target.head() && "CHECK".equals(rule.action())
                        && BillRowRules.fixedMatch(target.section(), rule, command.values(), frozen);
                if (!protectedRequired && !blocked) {
                    continue;
                }
            }
            var original = originals(previous, target);
            each(command, target, frame -> {
                if (!guard.matches().test(frame)) {
                    return;
                }
                var field = target.field();
                String label = frame.location() + " / " + rule.name() + "：";
                if ("LOCK".equals(rule.action()) || "HIDE".equals(rule.action())) {
                    var prior = target.head() && previous != null ? previous.values() : frame.rowId() == null ? null : original.get(frame.rowId());
                    check(!BillRowRules.changed(target.section(), field, frame.values(), prior, context), label + "字段已隐藏或锁定，不能修改");
                } else {
                    check(!"CHECK".equals(rule.action()) && !BillValues.empty(frame.values().get(field.key())), label + (rule.message() == null || rule.message().isBlank() ? "必填" : rule.message()));
                }
            });
        }
    }
}
