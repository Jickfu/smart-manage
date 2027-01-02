package sm.system.query;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.util.StringUtils;

import sm.system.exception.BizException;
import sm.system.form.PageForm;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

/**
 * 通用列表查询工具。
 *
 * <p>客户端字段键不会直接进入 SQL。每个领域 Service 必须显式提供字段白名单和方法引用，
 * 本工具只负责校验操作符、转换值并应用条件。</p>
 */
public final class ListQueryUtil {
    // 筛选协议只接受一个数组和具名操作符。数值直接读为十进制，避免先转 double 丢失 ID 末位。
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().enable(
            DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
            DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS,
            DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final int MAX_FILTER_JSON_LENGTH = 20_000;
    private static final int MAX_FILTER_COUNT = 20;

    private ListQueryUtil() {
    }

    public enum ValueType {
        STRING, NUMBER, LONG, ENUM, BOOLEAN, DATE, DATE_TIME
    }

    public enum Operator {
        CONTAINS, NOT_CONTAINS, EQ, NE, STARTS_WITH, ENDS_WITH, EMPTY, NOT_EMPTY, GT, GE, LT, LE, IN, TODAY, THIS_WEEK, THIS_MONTH, LAST_MONTH, PAST_MONTH, PAST_THREE_MONTHS, BETWEEN
    }

    public record Field<T>(
            SFunction<T, ?> column,
            ValueType valueType,
            Set<Operator> operators,
            boolean sortable) {
    }

    public static <T> Field<T> string(SFunction<T, ?> column, boolean sortable) {
        return new Field<>(column, ValueType.STRING,
                Set.of(Operator.CONTAINS, Operator.NOT_CONTAINS, Operator.EQ, Operator.NE,
                        Operator.STARTS_WITH, Operator.ENDS_WITH, Operator.EMPTY, Operator.NOT_EMPTY),
                sortable);
    }

    public static <T> Field<T> number(SFunction<T, ?> column, boolean sortable) {
        return new Field<>(column, ValueType.NUMBER,
                Set.of(Operator.EQ, Operator.NE, Operator.GT, Operator.GE, Operator.LT, Operator.LE),
                sortable);
    }

    /** bigint 标识直接绑定 Long，避免 PostgreSQL 将索引列转换为 numeric 后扫描全部记录。 */
    public static <T> Field<T> longNumber(SFunction<T, Long> column, boolean sortable) {
        return new Field<>(column, ValueType.LONG, number(column, sortable).operators(), sortable);
    }

    public static <T> Field<T> enumeration(SFunction<T, ?> column, boolean sortable) {
        return new Field<>(column, ValueType.ENUM, Set.of(Operator.IN), sortable);
    }

    public static <T> Field<T> bool(SFunction<T, ?> column, boolean sortable) {
        return new Field<>(column, ValueType.BOOLEAN, Set.of(Operator.IN), sortable);
    }

    public static <T> Field<T> date(SFunction<T, ?> column, boolean sortable) {
        return new Field<>(column, ValueType.DATE,
                Set.of(Operator.EQ, Operator.BETWEEN, Operator.TODAY, Operator.THIS_WEEK,
                        Operator.THIS_MONTH, Operator.LAST_MONTH, Operator.PAST_MONTH,
                        Operator.PAST_THREE_MONTHS),
                sortable);
    }

    public static <T> Field<T> dateTime(SFunction<T, ?> column, boolean sortable) {
        return new Field<>(column, ValueType.DATE_TIME,
                Set.of(Operator.EQ, Operator.BETWEEN, Operator.TODAY, Operator.THIS_WEEK,
                        Operator.THIS_MONTH, Operator.LAST_MONTH, Operator.PAST_MONTH,
                        Operator.PAST_THREE_MONTHS),
                sortable);
    }

    public static <T> void apply(
            LambdaQueryWrapper<T> wrapper,
            PageForm form,
            Map<String, Field<T>> fields) {
        apply(wrapper, form, fields, Clock.systemUTC());
    }

    static <T> void apply(LambdaQueryWrapper<T> wrapper, PageForm form,
            Map<String, Field<T>> fields, Clock clock) {
        applyFilters(wrapper, parseFilters(form.getFilters()), fields, businessToday(clock));
        applySort(wrapper, form.getSortField(), form.getSortOrder(), fields);
    }

    // 与调度和日期展示一致；一次查询固定日期，避免午夜多个条件使用不同基准。
    static LocalDate businessToday(Clock clock) {
        return LocalDate.now(clock.withZone(BusinessTime.ZONE));
    }

    public static boolean hasSort(PageForm form) {
        return StringUtils.hasText(form.getSortField());
    }

    public static boolean isSortedBy(PageForm form, String field) {
        return field != null && field.equals(form.getSortField());
    }

    public static List<Condition> parseFilters(String filtersJson) {
        if (!StringUtils.hasText(filtersJson)) {
            return Collections.emptyList();
        }
        if (filtersJson.length() > MAX_FILTER_JSON_LENGTH) {
            throw parameterError("筛选条件过长");
        }
        try {
            List<Condition> conditions = OBJECT_MAPPER.readValue(
                    filtersJson, new TypeReference<List<Condition>>() {
                    });
            if (conditions == null) {
                throw parameterError("筛选条件格式错误");
            }
            if (conditions.size() > MAX_FILTER_COUNT) {
                throw parameterError("筛选条件数量不能超过" + MAX_FILTER_COUNT);
            }
            return conditions;
        } catch (JsonProcessingException exception) {
            throw parameterError("筛选条件格式错误");
        }
    }

    private static <T> void applyFilters(
            LambdaQueryWrapper<T> wrapper,
            List<Condition> conditions,
            Map<String, Field<T>> fields, LocalDate today) {
        for (Condition condition : conditions) {
            if (condition == null || !StringUtils.hasText(condition.field()) || condition.operator() == null) {
                throw parameterError("筛选字段和操作符不能为空");
            }
            Field<T> field = fields.get(condition.field());
            if (field == null) {
                throw parameterError("不支持筛选字段：" + condition.field());
            }
            if (!field.operators().contains(condition.operator())) {
                throw parameterError("字段不支持该筛选操作：" + condition.field());
            }
            applyCondition(wrapper, field, condition, today);
        }
    }

    private static <T> void applyCondition(
            LambdaQueryWrapper<T> wrapper,
            Field<T> field,
            Condition condition, LocalDate today) {
        SFunction<T, ?> column = field.column();
        Operator operator = condition.operator();
        if (field.valueType() == ValueType.DATE || field.valueType() == ValueType.DATE_TIME) {
            var range = dateBounds(field.valueType(), condition, today);
            wrapper.ge(column, range.begin()).lt(column, range.endExclusive());
            return;
        }
        switch (operator) {
            case CONTAINS -> wrapper.like(column, requiredLikeText(condition));
            case NOT_CONTAINS -> wrapper.notLike(column, requiredLikeText(condition));
            case STARTS_WITH -> wrapper.likeRight(column, requiredLikeText(condition));
            case ENDS_WITH -> wrapper.likeLeft(column, requiredLikeText(condition));
            case EMPTY -> wrapper.and(nested -> nested.isNull(column).or().eq(column, ""));
            case NOT_EMPTY -> wrapper.isNotNull(column).ne(column, "");
            case IN -> applyIn(wrapper, field, condition);
            case EQ, NE, GT, GE, LT, LE -> applyComparison(wrapper, field, condition);
            default -> throw parameterError("无效筛选操作");
        }
    }

    private static <T> void applyIn(
            LambdaQueryWrapper<T> wrapper,
            Field<T> field,
            Condition condition) {
        if (condition.values() == null || condition.values().isEmpty()) {
            throw parameterError("多选筛选值不能为空");
        }
        List<Object> values = condition.values().stream()
                .map(value -> convertScalar(field.valueType(), value))
                .toList();
        wrapper.in(field.column(), values);
    }

    private static <T> void applyComparison(
            LambdaQueryWrapper<T> wrapper,
            Field<T> field,
            Condition condition) {
        Object value = convertScalar(field.valueType(), condition.value());
        switch (condition.operator()) {
            case EQ -> wrapper.eq(field.column(), value);
            case NE -> wrapper.ne(field.column(), value);
            case GT -> wrapper.gt(field.column(), value);
            case GE -> wrapper.ge(field.column(), value);
            case LT -> wrapper.lt(field.column(), value);
            case LE -> wrapper.le(field.column(), value);
            default -> throw parameterError("无效比较操作");
        }
    }

    /** 单表和联表统一转换为左闭右开区间。只传日期的已保存方案仍按自然日查询。 */
    record DateBounds(Object begin, Object endExclusive) {
    }

    static DateBounds dateBounds(ValueType type, Condition condition, LocalDate today) {
        LocalDate begin;
        LocalDate endExclusive;
        switch (condition.operator()) {
            case EQ -> {
                if (type == ValueType.DATE_TIME) {
                    return timeBounds(condition.value(), condition.value());
                }
                begin = parseDate(condition.value());
                endExclusive = begin.plusDays(1);
            }
            case TODAY -> {
                begin = today;
                endExclusive = today.plusDays(1);
            }
            case THIS_WEEK -> {
                begin = today.with(java.time.DayOfWeek.MONDAY);
                endExclusive = begin.plusWeeks(1);
            }
            case THIS_MONTH -> {
                begin = today.withDayOfMonth(1);
                endExclusive = begin.plusMonths(1);
            }
            case LAST_MONTH -> {
                begin = today.withDayOfMonth(1).minusMonths(1);
                endExclusive = begin.plusMonths(1);
            }
            case PAST_MONTH -> {
                begin = today.minusMonths(1);
                endExclusive = today.plusDays(1);
            }
            case PAST_THREE_MONTHS -> {
                begin = today.minusMonths(3);
                endExclusive = today.plusDays(1);
            }
            case BETWEEN -> {
                if (condition.values() == null || condition.values().size() != 2) {
                    throw parameterError("日期范围必须包含开始和结束日期");
                }
                if (type == ValueType.DATE_TIME) {
                    return timeBounds(condition.values().getFirst(), condition.values().getLast());
                }
                begin = parseDate(condition.values().get(0));
                LocalDate inclusiveEnd = parseDate(condition.values().get(1));
                if (inclusiveEnd.isBefore(begin)) {
                    throw parameterError("结束日期不能早于开始日期");
                }
                endExclusive = inclusiveEnd.plusDays(1);
            }
            default -> throw parameterError("无效日期操作");
        }
        return type == ValueType.DATE
                ? new DateBounds(begin, endExclusive)
                : new DateBounds(begin.atStartOfDay(), endExclusive.atStartOfDay());
    }

    private static DateBounds timeBounds(Object first, Object last) {
        var begin = timeBoundary(first, false);
        var end = timeBoundary(last, true);
        if (!end.isAfter(begin)) {
            throw parameterError("结束日期时间不能早于开始日期时间");
        }
        return new DateBounds(begin, end);
    }

    /** 查询精度由实际选择决定，结束时包含这一天或这一秒内的全部记录。 */
    private static LocalDateTime timeBoundary(Object value, boolean end) {
        if (value instanceof String text && text.contains(":")) {
            try {
                var time = BusinessTime.parse(text);
                if (time.getNano() != 0) {
                    throw parameterError("日期时间筛选请精确到秒");
                }
                return end ? time.plusSeconds(1) : time;
            } catch (java.time.DateTimeException exception) {
                throw parameterError("日期时间格式无效");
            }
        }
        var date = parseDate(value);
        return (end ? date.plusDays(1) : date).atStartOfDay();
    }

    private static <T> void applySort(
            LambdaQueryWrapper<T> wrapper,
            String sortField,
            String sortOrder,
            Map<String, Field<T>> fields) {
        if (!StringUtils.hasText(sortField)) {
            return;
        }
        Field<T> field = fields.get(sortField);
        if (field == null || !field.sortable()) {
            throw parameterError("不支持排序字段：" + sortField);
        }
        boolean ascending;
        if ("ASC".equalsIgnoreCase(sortOrder)) {
            ascending = true;
        } else if ("DESC".equalsIgnoreCase(sortOrder)) {
            ascending = false;
        } else {
            throw parameterError("排序方向必须为 ASC 或 DESC");
        }
        wrapper.orderBy(true, ascending, field.column());
    }

    /** 单表和联表使用同一套标量转换，不把复合条件误当作普通文本。 */
    static Object convertScalar(ValueType type, Object rawValue) {
        if (rawValue == null) {
            throw parameterError("筛选值不能为空");
        }
        if (rawValue instanceof Map<?, ?> || rawValue instanceof List<?>) {
            throw parameterError("筛选值格式错误");
        }
        String text = String.valueOf(rawValue).trim();
        if (!StringUtils.hasText(text)) {
            throw parameterError("筛选值不能为空");
        }
        try {
            return switch (type) {
                case STRING, ENUM -> text;
                case LONG -> Long.valueOf(text);
                case NUMBER -> new BigDecimal(text);
                case BOOLEAN -> {
                    if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                        throw parameterError("布尔筛选值必须为 true 或 false");
                    }
                    yield Boolean.valueOf(text);
                }
                case DATE -> LocalDate.parse(text);
                case DATE_TIME -> LocalDateTime.parse(text);
            };
        } catch (NumberFormatException | java.time.format.DateTimeParseException exception) {
            throw parameterError("筛选值格式错误");
        }
    }

    private static String requiredLikeText(Condition condition) {
        return escapeLike((String) convertScalar(ValueType.STRING, condition.value()));
    }

    /** PostgreSQL LIKE 默认使用反斜线转义。只处理输入原文，匹配范围的百分号由调用方添加。 */
    public static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    static LocalDate parseDate(Object rawValue) {
        if (rawValue == null) {
            throw parameterError("日期筛选值不能为空");
        }
        try {
            LocalDate date = LocalDate.parse(String.valueOf(rawValue));
            // 两种查询都用次日作为排他上界，最大日期可解析但无法再加一天。
            if (date.equals(LocalDate.MAX)) {
                throw parameterError("日期筛选值超出支持范围");
            }
            return date;
        } catch (java.time.format.DateTimeParseException exception) {
            throw parameterError("日期筛选值格式错误");
        }
    }

    private static BizException parameterError(String message) {
        return new BizException(ResultEnum.PARAM_ERROR, message);
    }

    public record Condition(
            String field,
            // 前端类型用于渲染控件，使用小写 string/number/date 等值；后端以字段白名单类型为准。
            String type,
            Operator operator,
            Object value,
            List<Object> values) {
    }
}
