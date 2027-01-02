package sm.domain.sys.development.billdesign.service;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import sm.domain.sys.development.billdesign.contract.BillActionHandler;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.model.form.BillActionForm;
import sm.domain.sys.development.billdesign.model.form.BillActionForm.Input;
import sm.domain.sys.development.billdesign.model.form.BillActionForm.Step;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillActionResultVO.Change;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 同一命令的有序计算步骤。输出按实体及行隔离，禁止跨行隐式读取或调用其他业务命令。 */
final class BillActionServices {
    private static final Set<String> TYPES = Set.of("TEXT", "BOOLEAN", "INTEGER", "DECIMAL", "DATE", "DATETIME");
    private static final Set<String> KINDS = Set.of("FIELD", "SUM", "LITERAL", "OUTPUT", "CONTEXT");
    private static final Map<String, String> CONTEXT = Map.of("bizDate", "DATE", "userId", "TEXT", "orgId", "TEXT", "billId", "TEXT");

    private BillActionServices() {
    }

    private record Assignment(String key, String name, String type) implements BillActionHandler {
        @Override
        public Definition definition() {
            return new Definition(key, name, List.of(new BillOperationPlugin.Parameter("value", "取值", List.of(type))), Set.of("value"));
        }

        @Override
        public boolean supportsPreparation() {
            return true;
        }

        @Override
        public Map<String, Object> apply(Context context) {
            return context.arguments();
        }
    }

    static Stream<BillActionHandler> assignments() {
        return Stream.of(new Assignment("assignAmount.v1", "回填数值", "DECIMAL"), new Assignment("assignInteger.v1", "回填整数", "INTEGER"),
                new Assignment("assignText.v1", "回填文本", "TEXT"), new Assignment("assignDate.v1", "回填日期", "DATE"),
                new Assignment("assignFlag.v1", "回填布尔值", "BOOLEAN"));
    }

    static boolean stepOnly(BillActionHandler handler) {
        return handler instanceof Assignment;
    }

    static List<String> events(BillActionHandler handler) {
        if (stepOnly(handler)) {
            return List.of("command.service");
        }
        boolean allowed = handler.definition().parameters().stream().allMatch(parameter -> parameter.types().size() == 1 && TYPES.contains(parameter.types().getFirst()));
        return allowed ? List.of("command.execute", "command.service") : List.of("command.execute");
    }

    static void structure(BillActionForm command) {
        if (command.steps() == null) {
            return;
        }
        var ids = new HashSet<String>();
        check(command.steps().size() <= 16, "每项操作最多配置16个后续服务");
        for (var step : command.steps()) {
            check(step != null && step.id() != null && step.id().matches("[a-zA-Z0-9_-]{1,60}") && BillChecks.safeKey(step.id()) && ids.add(step.id())
                    && step.handler() != null && step.entityId() != null && step.inputs() != null && step.outputs() != null
                    && step.inputs().size() <= 100 && step.outputs().size() <= 100, "请核对服务标识、运行实体和参数");
            for (var input : step.inputs().values()) {
                check(input != null && input.kind() != null && KINDS.contains(input.kind())
                        && ("LITERAL".equals(input.kind()) ? input.source() == null && input.literal() != null : input.source() != null && input.literal() == null)
                        && (input.property() == null || "FIELD".equals(input.kind())), "操作服务参数来源无效");
            }
        }
    }

    static boolean allowed(BillActionForm command, BillFieldAccess fields) {
        return command.steps() == null || command.steps().stream().allMatch(step -> (step.when() == null || fields.readable(step.when().fieldId()))
                && step.inputs().values().stream().allMatch(input -> !Set.of("FIELD", "SUM").contains(input.kind()) || fields.readable(input.source()))
                && step.outputs().values().stream().allMatch(fields::writable));
    }

    private record Column(Section section, Field field) {
    }

    private static Map<String, Column> columns(BillDefinitionForm model) {
        var result = new HashMap<String, Column>();
        model.entities().forEach(section -> section.fields().forEach(field -> result.put(field.id(), new Column(section, field))));
        return result;
    }

    private static Section section(BillDefinitionForm model, Step step) {
        var result = model.entities().stream().filter(item -> item.id().equals(step.entityId())).findFirst().orElse(null);
        check(result != null, "服务运行实体不存在：" + step.entityId());
        return result;
    }

    static void validate(BillDefinitionForm model, BillActionForm command, Set<String> written, Map<String, BillActionHandler> handlers) {
        if (command.steps() == null) {
            return;
        }
        structure(command);
        var fields = columns(model);
        var outputs = new HashMap<String, String>();
        var targets = new HashSet<>(written);
        var dependencies = new HashSet<String>();
        for (var step : command.steps()) {
            var service = handlers.get(step.handler());
            check(service != null && events(service).contains("command.service"), "操作服务未部署或参数类型不适用：" + step.handler());
            check(!BillRemainingPlan.KEY.equals(command.handler()) || service.supportsPreparation(), "补齐计划只能配置支持预览的服务");
            var definition = service.definition();
            var section = section(model, step);
            if (step.when() != null) {
                BillFieldChecks.condition(section, definition.name(), step.when());
            }
            check(definition.parameters().size() == step.inputs().size() && definition.writable().containsAll(step.outputs().keySet()), "请核对服务参数：" + definition.name());
            for (var parameter : definition.parameters()) {
                var input = step.inputs().get(parameter.key());
                check(input != null, "请配置服务参数取值：" + parameter.name());
                String type = parameter.types().getFirst();
                check(type.equals(inputType(input, type, section, fields, outputs)), "服务输入类型不匹配：" + definition.name() + " / " + parameter.name());
                if ("OUTPUT".equals(input.kind())) {
                    dependencies.add(input.source());
                }
                if (step.outputs().containsKey(parameter.key())) {
                    var target = fields.get(step.outputs().get(parameter.key()));
                    check(target != null && target.section().equals(section) && target.field().type().equals(type)
                            && targets.add(target.field().id()) && BillFieldChecks.acceptsDraftValue(target.field()) && !BillRulePlan.calculated(model, target.field().id())
                            && (model.dataPolicy() == null || !target.field().id().equals(model.dataPolicy().selfField())), "服务输出不可写、跨实体或重复回填：" + definition.name());
                }
            }
            // 只允许无条件执行的前序服务提供结果，避免跳过步骤时读取未赋值的变量。
            if (step.when() == null) {
                definition.parameters().stream().filter(param -> definition.writable().contains(param.key()))
                        .forEach(param -> outputs.put(step.entityId() + ":" + step.id() + "." + param.key(), param.types().getFirst()));
            }
        }
        for (var step : command.steps()) {
            check(!step.outputs().isEmpty() || dependencies.stream().anyMatch(key -> key.startsWith(step.id() + ".")), "服务未绑定回填字段或后序输出：" + step.handler());
        }
    }

    private static String inputType(Input input, String expected, Section scope, Map<String, Column> columns, Map<String, String> outputs) {
        return switch (input.kind()) {
            case "LITERAL" -> BillRulePlan.validLiteral(expected, input.literal()) ? expected : null;
            case "CONTEXT" -> CONTEXT.get(input.source());
            case "OUTPUT" -> outputs.get(scope.id() + ":" + input.source());
            case "FIELD", "SUM" -> {
                var source = columns.get(input.source());
                check(source != null, "服务来源字段不存在");
                if ("SUM".equals(input.kind())) {
                    check(!"head".equals(source.section().key()) && ("head".equals(scope.key()) || scope.id().equals(source.section().parentEntryId()))
                            && Set.of("INTEGER", "DECIMAL").contains(source.field().type()), "合计须明确使用本单分录或当前父行的子表数量");
                } else {
                    check("head".equals(source.section().key()) || scope.equals(source.section()) || source.section().id().equals(scope.parentEntryId()), "只能读取单头、所属父行或当前行");
                }
                if (input.property() == null) {
                    yield source.field().type();
                }
                var type = BillObjectRefChecks.propertyType(source.field(), input.property());
                check(type != null && !BillFieldChecks.multiple(source.field()), "引用属性未公开");
                yield "ENUM".equals(type) ? "TEXT" : type;
            }
            default -> null;
        };
    }

    private record Frame(Section scope, Map<String, Object> values, Integer position, Long rowId, Long parentId, Integer parentPosition) {
    }

    static void execute(Access access, BillActionForm command, BillSaveForm form, List<String> locked, Map<String, BillActionHandler> handlers, BillReferences references,
            List<Change> changes, boolean preview) {
        if (command.steps() == null || command.steps().isEmpty()) {
            return;
        }
        var fields = columns(access.model());
        var variables = new HashMap<String, Object>();
        for (var step : command.steps()) {
            var service = handlers.get(step.handler());
            check(!preview || service.supportsPreparation(), "服务不能参加预览：" + service.definition().name());
            var section = section(access.model(), step);
            var referenceIds = new HashSet<String>();
            step.inputs().values().stream().filter(input -> input.property() != null).forEach(input -> referenceIds.add(input.source()));
            var projected = referenceIds.isEmpty() ? null : references.resolve(access.model(), form, access.orgId(), referenceIds);
            // 每次执行步骤时只建一次父行索引，避免按子行重复匹配或逐行请求引用。
            var parents = new HashMap<Long, Integer>();
            if (section.parentEntryId() != null) {
                var parent = access.model().entities().stream().filter(item -> item.id().equals(section.parentEntryId())).findFirst().orElseThrow();
                var records = form.entries().get(parent.key());
                for (int index = 0; index < records.size(); index++) {
                    parents.put(records.get(index).id(), index + 1);
                }
            }
            var entries = form.entries().get(section.key());
            int count = "head".equals(section.key()) ? 1 : entries.size();
            for (int index = 0; index < count; index++) {
                var row = entries == null ? null : entries.get(index);
                var frame = row == null
                        ? new Frame(section, form.values(), null, form.id(), null, null)
                        : new Frame(section, row.values(), index + 1, row.id(), row.parentRowId(), parents.get(row.parentRowId()));
                if (step.when() != null && !BillRowRules.matches(section, frame.values(), step.when())) {
                    continue;
                }
                long start = System.nanoTime();
                boolean success = false;
                try {
                    run(access, command, step, form, locked, service, fields, projected, changes, frame, variables);
                    success = true;
                } catch (BizException failure) {
                    if (failure.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
                        throw failure;
                    }
                    var location = (frame.parentPosition() == null ? "" : "父行" + frame.parentPosition() + " / ") + section.name()
                            + (row == null ? "" : "第" + (index + 1) + "行");
                    throw new BizException(ResultEnum.PARAM_ERROR, location + " / " + service.definition().name() + "：" + failure.getMsg());
                } finally {
                    if (!preview) {
                        BillExecution.phase("command.service", step.handler(), step.id(), System.nanoTime() - start, success);
                    }
                }
            }
        }
    }

    private static void run(Access access, BillActionForm command, Step step, BillSaveForm form, List<String> locked, BillActionHandler service, Map<String, Column> fields,
            BillReferences.Projection projection, List<Change> changes, Frame frame, Map<String, Object> variables) {
        var arguments = new HashMap<String, Object>();
        step.inputs().forEach((key, input) -> {
            var value = read(access, input, form, fields, projection, frame, variables);
            arguments.put(key, value instanceof List<?> items ? List.copyOf(items) : value);
        });
        var context = new BillActionHandler.Context(access.model().objectKey(), access.version(), command.id(), form.id(), form.version(), access.orgId(),
                access.userId(), Collections.unmodifiableMap(arguments));
        var result = service.apply(context);
        check(result != null && service.definition().writable().containsAll(result.keySet()), "服务返回了未声明的参数");
        result.forEach((key, value) -> {
            String type = service.definition().parameters().stream().filter(item -> item.key().equals(key)).findFirst().orElseThrow().types().getFirst();
            check(value == null || BillRulePlan.validLiteral(type, value), "服务返回类型不符：" + key);
            variables.put(frame.position() + ":" + step.id() + "." + key, value);
            if (!step.outputs().containsKey(key)) {
                return;
            }
            var field = fields.get(step.outputs().get(key)).field();
            var rules = field.rules();
            check(!locked.contains(field.id()) && (rules == null || !BillRowRules.matches(frame.scope(), frame.values(), rules.readOnlyWhen())
                    && (rules.visibleWhen() == null || BillRowRules.matches(frame.scope(), frame.values(), rules.visibleWhen()))), "字段当前不可编辑：" + field.name());
            check(value == null || BillValues.valid(field, value), "输出超出字段范围：" + field.name());
            if (!Objects.equals(frame.values().put(field.key(), value), value)) {
                changes.add(new Change(frame.scope().name(), frame.parentPosition(), frame.position(), field.name(), value, false));
            }
        });
    }

    private static Object read(Access access, Input input, BillSaveForm form, Map<String, Column> fields, BillReferences.Projection projection, Frame frame, Map<String, Object> variables) {
        if ("LITERAL".equals(input.kind())) {
            return input.literal();
        }
        if ("OUTPUT".equals(input.kind())) {
            String name = frame.position() + ":" + input.source();
            check(variables.containsKey(name), "前序服务未产生所需结果");
            return variables.get(name);
        }
        if ("CONTEXT".equals(input.kind())) {
            return switch (input.source()) {
                case "bizDate" -> form.bizDate().toString();
                case "userId" -> Long.toString(access.userId());
                case "orgId" -> Long.toString(access.orgId());
                default -> form.id().toString();
            };
        }
        var source = fields.get(input.source());
        var field = source.field();
        if ("SUM".equals(input.kind())) {
            var rows = form.entries().get(source.section().key());
            if (frame.position() != null) {
                rows = rows.stream().filter(row -> Objects.equals(frame.rowId(), row.parentRowId())).toList();
            }
            return BillValues.sum(rows, field);
        }
        var values = "head".equals(source.section().key())
                ? form.values()
                : source.section().equals(frame.scope())
                        ? frame.values()
                        : form.entries().get(source.section().key()).get(frame.parentPosition() - 1).values();
        var value = values.get(field.key());
        if (input.property() == null) {
            return value;
        }
        var property = projection.property(field, value, input.property());
        if (property != null && "BOOLEAN".equals(BillObjectRefChecks.propertyType(field, input.property()))) {
            check("true".equals(property) || "false".equals(property), "引用属性须为布尔值：" + field.name());
            return Boolean.valueOf(property);
        }
        return property;
    }
}
