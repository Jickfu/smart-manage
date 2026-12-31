package sm.domain.sys.development.billconversion.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Aggregate;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Filter;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Mapping;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Probe;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Target;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionTraceVO;
import sm.domain.sys.development.billconversion.service.ConversionExpressions.Expression;
import sm.domain.sys.development.billconversion.service.ConversionExpressions.Frame;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Entry;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 校验、发布和试算共用编译路径。仅在本次调用中持有已解析的字段和计算步骤，不跨组织缓存。 */
@Component
@RequiredArgsConstructor
class ConversionCompiler {
    private final FormulaCatalog functions;

    record Calculation(BillDraft draft, List<ConversionTraceVO> traces, List<ConversionIssueVO> issues, Map<String, List<Long>> rowSources) {
    }

    record Rows(Entry source, Predicate<Frame> filter) {
    }

    record Detail(Entry target, Rows rows) {
    }

    record Assignment(Field field, String onNull, Expression expression, Aggregate aggregate, Rows rows) {
    }

    record Plan(Predicate<Frame> applies, Expression date, Map<String, Detail> details, Map<String, List<Assignment>> assignments, Map<String, Expression> probes) {
        /** 适用性和取值使用同一份计划和快照，映射前插件仅在适用时执行。 */
        boolean matches(BillDocument document, LocalDate businessDate) {
            return applies.test(new Frame(document, businessDate, null));
        }

        Calculation calculate(BillDocument document, long orgId, LocalDate businessDate) {
            return new ConversionEvaluation(this).run(new Frame(document, businessDate, null), orgId);
        }
    }

    void checkStructure(ConversionRuleForm rule, List<Probe> probes) {
        new ConversionStructure().verify(rule, probes);
    }

    /** 允许尚未配完的表达式以及等待重绑的历史来源，不能保存无法在目标字段表中呈现的映射。 */
    void validateDraft(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target) {
        new ConversionBindings(source, target, functions).verify(rule);
    }

    Plan compile(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target, List<Probe> probes, List<ConversionIssueVO> issues) {
        // 已发布快照也会直接进入编译，不能只依赖设计时的目标候选过滤。
        check(target.supportsPushReceipt(), "目标代码单据未开放分录写入回执，请联系提供方");
        var plan = new Compilation(source, target, issues, functions).compile(rule, probes);
        return issues.isEmpty() ? plan : null;
    }

    private record Compilation(BillDescriptor source, BillDescriptor target, List<ConversionIssueVO> issues, FormulaCatalog functions) {
        Plan compile(ConversionRuleForm rule, List<Probe> probes) {
            var head = new ConversionExpressions(source, null, functions);
            var applies = bind("head", null, () -> head.filter(rule.condition()));
            var date = bind("head", "bizDate", () -> {
                check(rule.bizDate() != null && !"NULL".equals(rule.bizDate().kind()), "请设置目标业务日期");
                return head.compile(rule.bizDate(), ConversionType.DATE);
            });
            var details = details(rule);
            Set<String> accumulated = new HashSet<>();
            for (var binding : rule.writebacks()) {
                bind("writeback", binding.sourceFieldId(), () -> {
                    check("METADATA".equals(source.definitionSource()) && "METADATA".equals(target.definitionSource()), "累计反写需要两端均为设计器发布的单据");
                    Field receiver = source.fields().stream().filter(field -> field.id().equals(binding.sourceFieldId()) && field.accumulator()).findFirst().orElse(null);
                    check(receiver != null, "请选择源单头允许反写的只读数值字段");
                    check(accumulated.add(receiver.id()), "同一个源单累计字段只能配置一次");
                    Field amount = target.fields().stream().filter(field -> field.id().equals(binding.targetFieldId())).findFirst().orElse(null);
                    check(amount != null && !amount.accumulator() && receiver.type().equals(amount.type()), "请选择目标单头同类型且不会被反写的数值字段");
                    check(!"DECIMAL".equals(amount.type()) || amount.scale() <= receiver.scale(), "源单累计字段小数位不能少于目标字段");
                    return receiver;
                });
            }
            Map<String, List<Assignment>> assignments = new LinkedHashMap<>();
            Set<Target> mapped = new HashSet<>();
            for (var mapping : rule.mappings()) {
                var location = mapping.target();
                var item = bind(location.scope(), location.fieldId(), () -> {
                    check(mapped.add(location), "同一目标字段只能映射一次");
                    return assignment(mapping, details);
                });
                if (item != null) {
                    assignments.computeIfAbsent(location.scope(), scope -> new ArrayList<>()).add(item);
                }
            }
            required("head", target.fields(), mapped);
            for (var detail : details.values()) {
                if (detail.rows() != null) {
                    required(detail.target().id(), detail.target().fields(), mapped);
                }
            }
            Map<String, Expression> temporary = new LinkedHashMap<>();
            for (var probe : probes) {
                var expression = bind("probe", probe.name(), () -> {
                    check(probe.name() != null && !probe.name().isBlank(), "请填写临时试算项名称");
                    check(!temporary.containsKey(probe.name()), "临时试算项名称重复");
                    check(probe.type() != null && Set.of("TEXT", "DECIMAL", "BOOLEAN", "DATE").contains(probe.type()), "临时试算项类型不正确");
                    return head.compile(probe.value(), ConversionType.scalar(probe.type()));
                });
                temporary.put(probe.name(), expression);
            }
            return new Plan(applies, date, details, assignments, temporary);
        }

        private Map<String, Detail> details(ConversionRuleForm rule) {
            var results = new LinkedHashMap<String, Detail>();
            var configured = new HashSet<String>();
            for (var entry : rule.entries()) {
                String scope = entry.targetEntryId();
                var detail = bind(scope, null, () -> {
                    check(configured.add(scope), "目标分录不能重复关联");
                    var targetEntry = entry(target, scope);
                    Rows selection = "EMPTY".equals(entry.mode()) ? null : rows(entry.sourceEntryId(), entry.filter());
                    return new Detail(targetEntry, selection);
                });
                if (detail != null) {
                    results.put(scope, detail);
                }
            }
            for (var entry : target.entries()) {
                if (!configured.contains(entry.id())) {
                    issues.add(new ConversionIssueVO(entry.id(), null, null, "请明确分录“" + entry.name() + "”的生成方式"));
                }
            }
            return results;
        }

        private Rows rows(String sourceId, Filter filter) {
            var selected = entry(source, sourceId);
            return new Rows(selected, new ConversionExpressions(source, selected, functions).filter(filter));
        }

        private static Entry entry(BillDescriptor descriptor, String id) {
            check(id != null && !"head".equals(id) && !"probe".equals(id), "请选择有效的分录");
            return descriptor.entries().stream().filter(item -> item.id().equals(id)).findFirst()
                    .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "所选分录不存在或已移除"));
        }

        private Assignment assignment(Mapping mapping, Map<String, Detail> details) {
            var location = mapping.target();
            List<Field> fields = target.fields();
            Entry sourceEntry = null;
            Aggregate aggregate = mapping.aggregate();
            Rows selection = null;
            if (!"head".equals(location.scope())) {
                var detail = details.get(location.scope());
                check(detail != null && detail.rows() != null, "请先为目标分录指定有效的逐行关联");
                check(aggregate == null, "仅单头可以聚合源分录");
                sourceEntry = detail.rows().source();
                fields = detail.target().fields();
            } else if (aggregate != null) {
                selection = rows(aggregate.sourceEntryId(), aggregate.filter());
                sourceEntry = selection.source();
            }
            var field = fields.stream().filter(item -> item.id().equals(location.fieldId())).findFirst()
                    .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "目标字段不存在或已移除"));
            check(field.writable(), "目标维护的字段不允许映射");
            check(mapping.onNull() != null, "请选择空值处理方式");
            if (field.required()) {
                check(!"NULL".equals(mapping.onNull()), "必填字段不能写空");
                check(!"OMIT".equals(mapping.onNull()) || field.defaulted(), "必填字段没有可用默认值");
            }
            var type = ConversionType.of(field);
            ConversionBindings.checkConstants(target, field, mapping.value());
            if (aggregate != null && "COUNT".equals(aggregate.mode())) {
                check(type.numeric(), "计数结果只能写入数值字段");
                return new Assignment(field, mapping.onNull(), null, aggregate, selection);
            }
            check(aggregate == null || !"SUM".equals(aggregate.mode()) || type.numeric(), "只有数值字段可以合计");
            if (mapping.value() != null && "NULL".equals(mapping.value().kind()) && aggregate == null) {
                check(!"ERROR".equals(mapping.onNull()), "显式空值与遇空报错不能同时使用");
            }
            var expression = new ConversionExpressions(source, sourceEntry, functions).compile(mapping.value(), type);
            return new Assignment(field, mapping.onNull(), expression, aggregate, selection);
        }

        private void required(String scope, List<Field> fields, Set<Target> mapped) {
            for (var field : fields) {
                if (field.writable() && field.required() && !field.defaulted() && !mapped.contains(new Target(scope, field.id()))) {
                    issues.add(new ConversionIssueVO(scope, field.id(), null, "请为必填字段“" + field.name() + "”设置映射"));
                }
            }
        }

        /** 每个可定位项独立编译，单项错误不阻断其他目标的检查。存在诊断时整份计划不可执行。 */
        private <T> T bind(String scope, String fieldId, Supplier<T> compiler) {
            try {
                return compiler.get();
            } catch (BizException failure) {
                issues.add(new ConversionIssueVO(scope, fieldId, null, failure.getMsg()));
                return null;
            }
        }
    }
}
