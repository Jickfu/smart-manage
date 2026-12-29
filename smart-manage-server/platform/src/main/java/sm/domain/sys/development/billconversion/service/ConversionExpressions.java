package sm.domain.sys.development.billconversion.service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Condition;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Filter;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Value;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;
import static sm.domain.sys.development.billconversion.service.ConversionType.DATE;
import static sm.domain.sys.development.billconversion.service.ConversionType.INTEGER;
import static sm.domain.sys.development.billconversion.service.ConversionType.TEXT;

/** 一次只绑定单头和一个源分录。先解析所有分支的依赖与类型，再在已授权快照上求值。 */
record ConversionExpressions(BillDescriptor source, BillDescriptor.Entry entry) {
    record Frame(BillDocument document, LocalDate businessDate, BillDocument.Row row) {
        Frame at(BillDocument.Row sourceRow) {
            return new Frame(document, businessDate, sourceRow);
        }
    }

    record Result(Object value, String description) {
        Result prefix(String prefix) {
            return new Result(value, prefix + description);
        }
    }

    record Expression(ConversionType type, Function<Frame, Result> evaluate) {
        Result read(Frame frame) {
            var result = evaluate.apply(frame);
            type.validate(result.value());
            return result;
        }
    }

    Expression compile(Value value, ConversionType target) {
        check(value != null, "请配置字段取值");
        return switch (value.kind()) {
            case "NULL" -> new Expression(target, frame -> new Result(null, "空值"));
            case "LITERAL" -> {
                target.constant(value.literal());
                yield new Expression(target, frame -> new Result(value.literal(), "固定值"));
            }
            case "CONDITION" -> branches(value, target);
            default -> {
                Expression expression = source(value);
                target.accepts(expression.type());
                yield expression;
            }
        };
    }

    private Expression branches(Value value, ConversionType target) {
        check(!value.branches().isEmpty() && value.otherwise() != null, "请至少添加一个条件分支并设置其余情况");
        record Branch(Predicate<Frame> matches, Expression value) {
        }
        var choices = new ArrayList<Branch>();
        for (var branch : value.branches()) {
            check(branch.condition() != null && !branch.condition().conditions().isEmpty(), "请配置分支条件");
            choices.add(new Branch(filter(branch.condition()), compile(branch.value(), target)));
        }
        var otherwise = compile(value.otherwise(), target);
        return new Expression(target, frame -> {
            for (int index = 0; index < choices.size(); index++) {
                var branch = choices.get(index);
                if (branch.matches().test(frame)) {
                    return branch.value().read(frame).prefix("命中第" + (index + 1) + "个分支，");
                }
            }
            return otherwise.read(frame).prefix("其余情况，");
        });
    }

    Predicate<Frame> filter(Filter filter) {
        if (filter == null || filter.conditions().isEmpty()) {
            return frame -> true;
        }
        var predicates = filter.conditions().stream().map(this::condition).toList();
        boolean all = "ALL".equals(filter.logic());
        return frame -> {
            // 不因其他条件命中就忽略本组中失效或无权访问的引用。
            boolean result = all;
            for (var predicate : predicates) {
                boolean matches = predicate.test(frame);
                result = all ? result && matches : result || matches;
            }
            return result;
        };
    }

    private Predicate<Frame> condition(Condition condition) {
        var left = source(condition.left());
        if (condition.right() != null) {
            check(!readsIdentity(condition.left()), "不能用实例标识配置条件，请改用编码或名称");
        }
        left.type().comparison(condition.operator(), condition.right());
        return frame -> left.type().matches(left.read(frame).value(), condition.operator(), condition.right());
    }

    static boolean readsIdentity(Value value) {
        return value != null && ("id".equals(value.propertyId()) || "HEADER".equals(value.kind()) && "id".equals(value.key())
                || value.arguments() != null && value.arguments().stream().anyMatch(ConversionExpressions::readsIdentity));
    }

    private Expression source(Value value) {
        check(value != null, "请指定来源");
        return switch (value.kind()) {
            case "HEADER" -> header(value.key());
            case "PARAMETER" -> {
                check("businessDate".equals(value.key()), "请使用本次试算的业务日期参数");
                yield new Expression(DATE, frame -> new Result(frame.businessDate().toString(), "本次业务日期"));
            }
            case "FIELD" -> field(value);
            case "FUNCTION" -> function(value);
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "请使用系统摘要、字段、参数或函数作为条件来源");
        };
    }

    private static Expression header(String key) {
        check(key != null, "请选择源单摘要");
        return switch (key) {
            case "id" -> new Expression(TEXT, frame -> new Result(Long.toString(frame.document().header().id()), "源单标识"));
            case "number" -> new Expression(TEXT, frame -> new Result(frame.document().header().number(), "源单编号"));
            case "bizDate" -> new Expression(DATE, frame -> new Result(frame.document().header().bizDate().toString(), "源单业务日期"));
            case "billStatus" -> new Expression(TEXT, frame -> new Result(frame.document().header().billStatus(), "源单状态"));
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "未知的源单摘要");
        };
    }

    private Expression field(Value value) {
        boolean head = "head".equals(value.scope());
        check(head || entry != null && entry.id().equals(value.scope()), "仅可读取单头和当前关联的源分录");
        var fields = head ? source.fields() : entry.fields();
        var field = fields.stream().filter(candidate -> candidate.id().equals(value.fieldId())).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "源字段不存在或已移除"));
        String label = (head ? "单头" : entry.name()) + " · " + field.name();
        String property = value.propertyId();
        var type = ConversionType.of(field);
        if (property == null) {
            return new Expression(type, frame -> new Result(read(head ? frame.document().head() : frame.row().data(), field, null), label));
        }
        check(!type.multi() && field.referenceProperties().contains(property), "引用属性未公开或来自多选字段");
        if (field.objectRef() != null) {
            for (var projection : field.objectRef().properties()) {
                if (property.equals(projection.id())) {
                    return new Expression(ConversionType.scalar(projection.type()), frame -> {
                        var result = read(head ? frame.document().head() : frame.row().data(), field, property);
                        if (result != null && "BOOLEAN".equals(projection.type())) {
                            check("true".equals(result) || "false".equals(result), "引用属性的布尔值无效");
                            result = Boolean.valueOf((String) result);
                        }
                        return new Result(result, label + " · " + projection.name());
                    });
                }
            }
        }
        String name = switch (property) {
            case "id" -> "标识";
            case "number" -> "编码";
            case "name" -> "名称";
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "引用属性未公开");
        };
        return new Expression(TEXT, frame -> new Result(read(head ? frame.document().head() : frame.row().data(), field, property), label + " · " + name));
    }

    private static Object read(BillDocument.Data data, Field field, String property) {
        check(data.values().containsKey(field.key()), "源字段未提供或不可读");
        Object value = data.values().get(field.key());
        if (field.target() == null || value == null) {
            return value;
        }
        // 即便整项复制 ID 也必须有对应的授权投影。缺失投影与已授权但属性为空不能互相替代。
        var ids = value instanceof List<?> items ? items : List.of(value);
        var references = data.references().getOrDefault(field.key(), List.of());
        String denied = "源引用已失效或不可读";
        check(ids.size() == references.size(), denied);
        for (int index = 0; index < ids.size(); index++) {
            var reference = references.get(index);
            check(reference.available() && Long.toString(reference.id()).equals(ids.get(index)), denied);
        }
        if (property == null) {
            return value;
        }
        check(value instanceof String && references.size() == 1, denied);
        var reference = references.getFirst();
        return switch (property) {
            case "id" -> value;
            case "number" -> reference.number();
            case "name" -> reference.name();
            default -> {
                check(reference.properties().containsKey(property), denied);
                yield reference.properties().get(property);
            }
        };
    }

    private Expression function(Value value) {
        boolean dates = "daysBetween.v1".equals(value.key());
        check(dates || "concat.v1".equals(value.key()), "函数未登记或版本已失效");
        check(value.arguments().size() == 2, "请提供两个函数参数");
        var parameter = dates ? DATE : TEXT;
        var first = compile(value.arguments().getFirst(), parameter);
        var second = compile(value.arguments().getLast(), parameter);
        return new Expression(dates ? INTEGER : TEXT, frame -> {
            var left = first.read(frame);
            var right = second.read(frame);
            String description = (dates ? "自然日差" : "文本拼接") + "（" + left.description() + "、" + right.description() + "）";
            if (left.value() == null || right.value() == null) {
                return new Result(null, description);
            }
            if (dates) {
                long days = ChronoUnit.DAYS.between(LocalDate.parse((String) left.value()), LocalDate.parse((String) right.value()));
                check(days >= 0, "结束日期不能早于开始日期");
                return new Result(Long.toString(days), description);
            }
            return new Result((String) left.value() + right.value(), description);
        });
    }
}
