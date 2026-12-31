package sm.domain.sys.base.numberrule.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntSupplier;

import sm.domain.sys.base.numberrule.contract.NumberPublication.Segment;
import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.contract.model.NumberSegmentType;
import sm.domain.sys.base.numberrule.contract.model.NumberVariableDefinition;
import sm.domain.sys.base.numberrule.model.NumberResetPeriod;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSegmentForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

final class NumberSegmentRenderer {
    private static final int MAX_NUMBER_LENGTH = 64;
    private static final Set<String> DATE_FORMATS = Set.of("yyyy", "yyyyMM", "yyyyMMdd");

    private NumberSegmentRenderer() {
    }

    static List<NumberRuleSegmentEntity> toSegments(List<NumberRuleSegmentForm> forms) {
        List<NumberRuleSegmentEntity> segments = new ArrayList<>(forms.size());
        for (NumberRuleSegmentForm form : forms) {
            segments.add(toSegment(new Segment(form.getSort(), form.getSegmentType(), form.getValue(), form.getFormat(), form.getLength(), form.getSeparator())));
        }
        return segments;
    }

    static NumberRuleSegmentEntity toSegment(Segment source) {
        var segment = new NumberRuleSegmentEntity();
        segment.setSort(source.sort());
        segment.setSegmentType(source.segmentType().trim().toUpperCase(Locale.ROOT));
        segment.setValue("SEQUENCE".equals(segment.getSegmentType()) || source.value() == null ? null : source.value().strip());
        segment.setFormat("DATE".equals(segment.getSegmentType()) && source.format() != null ? source.format().trim() : null);
        segment.setLength("SEQUENCE".equals(segment.getSegmentType()) ? source.length() : null);
        segment.setSeparator(source.separator() == null ? "" : source.separator());
        return segment;
    }

    static NumberScopeType requireScope(String value, NumberReferenceDefinition reference) {
        NumberScopeType scope;
        try {
            scope = NumberScopeType.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw invalid("流水作用域无效");
        }
        if (!reference.allowedScopes().contains(scope)) {
            throw invalid("编号引用不支持该流水作用域");
        }
        return scope;
    }

    /** 当前每类引用只使用一种编码变量，重复出现时按段数分配剩余长度。 */
    static OptionalInt validate(List<NumberRuleSegmentEntity> segments, NumberReferenceDefinition reference,
            NumberResetPeriod resetPeriod, long startValue) {
        if (segments == null || segments.isEmpty()) {
            throw invalid("编号格式段不能为空");
        }
        if (segments.size() > 20) {
            throw invalid("编号格式段不能超过20段");
        }
        Map<String, NumberVariableDefinition> variables = reference.variables().stream()
                .collect(java.util.stream.Collectors.toMap(NumberVariableDefinition::key, value -> value));
        boolean basicData = NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE.equals(reference.referenceKey());
        variables.put(NumberRuleBuiltInVariables.SYSTEM_DATE_KEY, NumberRuleBuiltInVariables.SYSTEM_DATE);
        int sequenceCount = 0;
        int expectedSort = 1;
        int minimumResultLength = 0;
        int variableSegments = 0;
        for (NumberRuleSegmentEntity segment : sorted(segments)) {
            if (!Integer.valueOf(expectedSort).equals(segment.getSort())) {
                throw invalid("编号格式段顺序必须连续");
            }
            expectedSort++;
            NumberSegmentType type = parseType(segment.getSegmentType());
            String separator = segment.getSeparator() == null ? "" : segment.getSeparator();
            if (separator.length() > 10) {
                throw invalid("段间分隔符不能超过10个字符");
            }
            if (basicData && separator.contains("/")) {
                throw invalid("基础资料编号的段间分隔符不能包含路径分隔符 /");
            }
            minimumResultLength += separator.length();
            switch (type) {
                case FIXED -> {
                    if (segment.getValue() == null || segment.getValue().isBlank()) {
                        throw invalid("固定值不能为空");
                    }
                    if (basicData && segment.getValue().contains("/")) {
                        throw invalid("基础资料编号的固定值不能包含路径分隔符 /");
                    }
                    minimumResultLength += segment.getValue().length();
                }
                case VARIABLE, DATE -> {
                    NumberVariableDefinition variable = variables.get(segment.getValue());
                    if (variable == null || variable.segmentType() != type) {
                        throw invalid("编号引用不支持变量：" + segment.getValue());
                    }
                    if (type == NumberSegmentType.DATE
                            && (segment.getFormat() == null || !DATE_FORMATS.contains(segment.getFormat()))) {
                        throw invalid("日期格式只支持 yyyy、yyyyMM 或 yyyyMMdd");
                    }
                    if (type == NumberSegmentType.DATE) {
                        minimumResultLength += segment.getFormat().length();
                    } else {
                        variableSegments++;
                    }
                }
                case SEQUENCE -> {
                    if (segment.getLength() == null || segment.getLength() < 1 || segment.getLength() > 18) {
                        throw invalid("流水号位数必须在1到18之间");
                    }
                    // 流水位数只规定补零宽度，起始值本身更长时不会截断。
                    minimumResultLength += Math.max(segment.getLength(), Long.toString(startValue).length());
                    sequenceCount++;
                }
            }
        }
        if (sequenceCount != 1) {
            throw invalid("编号格式必须且只能包含一个顺序号段");
        }
        if (minimumResultLength + variableSegments > MAX_NUMBER_LENGTH) {
            throw invalid("起始编号已超过64个字符，请调整格式段或起始值");
        }
        validatePeriod(segments, reference, resetPeriod);
        String pattern = compilePattern(segments);
        if (pattern.length() > 200) {
            throw invalid("编号格式定义不能超过200个字符");
        }
        rejectBoundarySpaces(pattern);
        // 每个变量至少占一位，重复引用同样占用长度。按出现次数分配剩余空间。
        return variableSegments == 0
                ? OptionalInt.empty()
                : OptionalInt.of((MAX_NUMBER_LENGTH - minimumResultLength) / variableSegments);
    }

    // 同一组织可在同一天补录不同业务日期。显示的日期必须能区分真正重置流水的分段。
    private static void validatePeriod(List<NumberRuleSegmentEntity> segments,
            NumberReferenceDefinition reference, NumberResetPeriod resetPeriod) {
        if (resetPeriod == NumberResetPeriod.NEVER) {
            return;
        }
        boolean businessDate = reference.variables().stream().anyMatch(variable -> variable.segmentType() == NumberSegmentType.DATE);
        boolean coversPeriod = segments.stream().anyMatch(segment -> "DATE".equals(segment.getSegmentType())
                && usesBusinessDate(segment) == businessDate
                && segment.getFormat().startsWith(resetPeriod.datePattern()));
        if (!coversPeriod) {
            throw invalid("当前重置周期要求编号包含" + (businessDate ? "业务日期" : "系统日期")
                    + "段，日期格式至少精确到 " + resetPeriod.datePattern());
        }
    }

    static boolean usesBusinessDate(NumberRuleSegmentEntity segment) {
        return "DATE".equals(segment.getSegmentType())
                && !NumberRuleBuiltInVariables.SYSTEM_DATE_KEY.equals(segment.getValue());
    }

    static void validateCategoryNumber(String number, int maxLength) {
        if (number.contains("/")) {
            throw invalid("节点编号使用分类编码时，分类编码不能包含路径分隔符 /");
        }
        if (number.length() > maxLength) {
            throw invalid("起始节点编号超过64个字符，当前规则要求分类编码不超过" + maxLength + "个字符");
        }
    }

    static String render(List<NumberRuleSegmentEntity> segments, long sequenceValue,
            NumberGenerationContext context, NumberVariableResolverRegistry resolvers, LocalDate systemDate) {
        return render(segments, sequenceValue, context.businessDate(), systemDate, key -> resolvers.resolve(key, context));
    }

    // 预览和维护共用组织长度校验。日常取号只检查本次实际渲染值。
    static OptionalInt validateForMaintenance(List<NumberRuleSegmentEntity> segments, NumberReferenceDefinition reference,
            NumberResetPeriod resetPeriod, long sequenceValue, IntSupplier organizationLength) {
        OptionalInt limit = validate(segments, reference, resetPeriod, sequenceValue);
        if (limit.isPresent() && segments.stream().anyMatch(segment -> "VARIABLE".equals(segment.getSegmentType())
                && "org.number".equals(segment.getValue())) && organizationLength.getAsInt() > limit.getAsInt()) {
            throw invalid("现有组织编码代入后编号超过64个字符，当前规则最多允许" + limit.getAsInt() + "位组织编码");
        }
        return limit;
    }

    static String preview(List<NumberRuleSegmentEntity> segments, NumberReferenceDefinition reference,
            NumberResetPeriod resetPeriod, long sequenceValue, IntSupplier organizationLength) {
        int sampleLimit = validateForMaintenance(segments, reference, resetPeriod, sequenceValue, organizationLength)
                .orElse(MAX_NUMBER_LENGTH);
        LocalDate today = LocalDate.now();
        return render(segments, sequenceValue, today, today, key -> sampleValue(key, sampleLimit));
    }

    private static String render(List<NumberRuleSegmentEntity> segments, long sequenceValue,
            LocalDate businessDate, LocalDate systemDate, Function<String, String> variableValue) {
        StringBuilder result = new StringBuilder();
        for (NumberRuleSegmentEntity segment : sorted(segments)) {
            NumberSegmentType type = parseType(segment.getSegmentType());
            switch (type) {
                case FIXED -> result.append(segment.getValue());
                case VARIABLE -> result.append(variableValue.apply(segment.getValue()));
                case DATE -> result.append(formatDate(usesBusinessDate(segment) ? businessDate : systemDate,
                        segment.getFormat()));
                // 流水属于业务编码，不能随当前节点的区域设置切换数字字符。
                case SEQUENCE -> result.append(String.format(Locale.ROOT, "%0" + segment.getLength() + "d", sequenceValue));
            }
            result.append(segment.getSeparator() == null ? "" : segment.getSeparator());
        }
        if (result.length() > MAX_NUMBER_LENGTH) {
            throw invalid("生成的编号超过64个字符，请调整格式段");
        }
        String number = result.toString();
        rejectBoundarySpaces(number);
        return number;
    }

    // 表单及外部引用按去除首尾空白后的编码匹配，不能生成下次保存时会变化的号码。
    private static void rejectBoundarySpaces(String value) {
        int first = value.codePointAt(0);
        int last = value.codePointBefore(value.length());
        if (Character.isWhitespace(first) || Character.isSpaceChar(first)
                || Character.isWhitespace(last) || Character.isSpaceChar(last)) {
            throw invalid("编号首尾不能包含空白，请检查首段和末段分隔符");
        }
    }

    static String compilePattern(List<NumberRuleSegmentEntity> segments) {
        StringBuilder pattern = new StringBuilder();
        for (NumberRuleSegmentEntity segment : sorted(segments)) {
            switch (parseType(segment.getSegmentType())) {
                case FIXED -> pattern.append(segment.getValue());
                case VARIABLE -> pattern.append('{').append(segment.getValue()).append('}');
                case DATE -> pattern.append('{').append(segment.getValue()).append(':')
                        .append(segment.getFormat()).append('}');
                case SEQUENCE -> pattern.append("{seq:").append(segment.getLength()).append('}');
            }
            pattern.append(segment.getSeparator() == null ? "" : segment.getSeparator());
        }
        return pattern.toString();
    }

    private static String sampleValue(String variableKey, int limit) {
        String sample = switch (variableKey) {
            case "org.number" -> "ORG";
            case "category.number" -> "CATEGORY";
            default -> "VALUE";
        };
        // 仅缩短模拟变量。正式取号使用完整编码，超长时明确拒绝。
        return sample.substring(0, Math.min(sample.length(), limit));
    }

    private static String formatDate(LocalDate date, String format) {
        if (date == null) {
            throw invalid("编号格式需要业务日期");
        }
        if (!DATE_FORMATS.contains(format)) {
            throw invalid("日期格式无效");
        }
        return date.format(DateTimeFormatter.ofPattern(format));
    }

    private static List<NumberRuleSegmentEntity> sorted(List<NumberRuleSegmentEntity> segments) {
        return segments.stream().sorted(Comparator.comparing(NumberRuleSegmentEntity::getSort)).toList();
    }

    private static NumberSegmentType parseType(String value) {
        try {
            return NumberSegmentType.valueOf(value);
        } catch (RuntimeException exception) {
            throw invalid("编号格式段类型无效");
        }
    }

    private static BizException invalid(String message) {
        return new BizException(ResultEnum.PARAM_ERROR, message);
    }
}
