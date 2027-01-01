package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 编译时比对公开类型和引用约束，试算时再按实际值核对长度、精度和枚举编码。 */
record ConversionType(String kind, Field field) {
    static final ConversionType TEXT = scalar("TEXT");
    static final ConversionType DATE = scalar("DATE");
    static final ConversionType INTEGER = scalar("INTEGER");

    static ConversionType scalar(String kind) {
        return new ConversionType(kind, null);
    }

    static ConversionType of(Field field) {
        // 代码对象的 USER/ORG/BASIC 与设计器中的同目标单选引用共用传值约定。
        return new ConversionType(field.target() != null && !"MULTI_REFERENCE".equals(field.type()) ? "REFERENCE" : field.type(), field);
    }

    /** 读取调用人已获授权的真实行值。禁止以本次申请量或历史贡献代替无权读取的字段。 */
    static BigDecimal quantity(Field field, BillDocument.Row row) {
        var type = of(field);
        check(type.numeric(), "数量字段必须是整数或小数");
        var values = row.data().values();
        check(values.containsKey(field.key()), "数量字段未提供或不可读");
        var value = values.get(field.key());
        check(value != null, "数量不能为空");
        type.validate(value);
        var amount = new BigDecimal((String) value);
        check(amount.signum() > 0, "数量必须大于零");
        return amount;
    }

    boolean numeric() {
        return "INTEGER".equals(kind) || "DECIMAL".equals(kind);
    }

    boolean multi() {
        return "MULTI_REFERENCE".equals(kind) || "MULTI_ENUM".equals(kind);
    }

    private boolean reference() {
        return "REFERENCE".equals(kind) || "MULTI_REFERENCE".equals(kind);
    }

    void accepts(ConversionType source) {
        check(kind.equals(source.kind) || "DECIMAL".equals(kind) && "INTEGER".equals(source.kind), "源值类型 " + source.kind + " 不能赋给 " + kind);
        if (reference()) {
            check(Objects.equals(field.target(), source.field.target()) && Objects.equals(field.category(), source.field.category())
                    && Objects.equals(objectKey(field), objectKey(source.field)), "引用目标或基础资料分类不匹配");
        }
        // 引用投影中的枚举只公开类型，须在实际取值后按目标核验编码。
        if (("ENUM".equals(kind) || "MULTI_ENUM".equals(kind)) && source.field != null) {
            check(source.field.options().stream().allMatch(option -> option.disabled() || enabled(option.value())), "源枚举存在目标未启用的编码");
        }
    }

    private static String objectKey(Field field) {
        return field.objectRef() == null ? null : field.objectRef().objectKey();
    }

    private boolean enabled(String code) {
        return field == null || field.options().stream().anyMatch(option -> !option.disabled() && option.value().equals(code));
    }

    void constant(Object value) {
        check(value != null, "请配置固定值，赋空请使用专门的空值选项");
        check(field == null || !field.required() || !empty(value), "必填字段的固定值不能为空");
        if (reference()) {
            check("BASIC".equals(field.target()) && field.filterFieldId() == null, "仅无同行依赖的基础资料可用固定标识，其余引用请读取编码或名称");
        }
        validate(value);
    }

    void validate(Object value) {
        if (value == null) {
            return;
        }
        if (multi()) {
            check(value instanceof List<?> selections && selections.size() <= 100 && new HashSet<>(selections).size() == selections.size(), "多选值应为不重复的编码数组，最多100项");
            for (var item : (List<?>) value) {
                check(item instanceof String, "多选值必须是文本编码");
                member((String) item);
            }
            return;
        }
        if ("BOOLEAN".equals(kind)) {
            check(value instanceof Boolean, "请使用布尔值");
            return;
        }
        check(value instanceof String raw && !raw.contains("\0"), "日期、数值和标识须使用无损文本");
        String text = (String) value;
        try {
            switch (kind) {
                case "TEXT" -> check(field == null || field.maxLength() == null || text.codePointCount(0, text.length()) <= field.maxLength(), "文本超过字段长度");
                case "ENUM", "REFERENCE" -> member(text);
                case "DATE" -> check(text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && LocalDate.parse(text).getYear() > 0, "日期格式不正确");
                case "DATETIME" -> check(text.length() <= 32 && text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T.*") && LocalDateTime.parse(text).getYear() > 0, "日期时间格式不正确");
                case "INTEGER" -> {
                    check(text.length() <= 32 && text.matches("-?[0-9]+"), "整数格式不正确");
                    Long.parseLong(text);
                }
                case "DECIMAL" -> {
                    check(text.length() <= 128 && text.matches("-?[0-9]+(?:\\.[0-9]+)?"), "小数格式不正确");
                    var decimal = new BigDecimal(text);
                    if (field != null && field.precision() != null && field.scale() != null) {
                        check(decimal.scale() <= field.scale() && (decimal.signum() == 0 || decimal.precision() - decimal.scale() <= field.precision() - field.scale()), "数值超过字段精度或小数位数");
                    }
                }
                default -> throw new BizException(ResultEnum.PARAM_ERROR, "不支持的字段类型");
            }
        } catch (NumberFormatException | DateTimeParseException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "数值越界或日期时间无效");
        }
    }

    private void member(String code) {
        if (reference()) {
            check(code.matches("[1-9][0-9]{0,18}") && (code.length() < 19 || code.compareTo(Long.toString(Long.MAX_VALUE)) <= 0), "引用标识无效");
        } else {
            check(enabled(code), "枚举编码不存在或已停用");
        }
    }

    void comparison(String operator, Object right) {
        if ("EMPTY".equals(operator) || "NOT_EMPTY".equals(operator)) {
            return;
        }
        check(!reference(), "不能固化引用标识作为比较值，请用编码或名称比较");
        check(!empty(right), "请填写比较值，空值应使用为空或非空条件");
        if (multi()) {
            check("CONTAINS".equals(operator), "多选只支持包含或空值判断");
            new ConversionType("ENUM", field).constant(right);
            return;
        }
        if ("CONTAINS".equals(operator)) {
            check("TEXT".equals(kind), "只有文本或多选支持包含");
        } else if (!"EQ".equals(operator) && !"NE".equals(operator)) {
            check(numeric() || Set.of("DATE", "DATETIME").contains(kind), "只有数值或日期时间支持大小比较");
        }
        constant(right);
    }

    boolean matches(Object left, String operator, Object right) {
        if ("EMPTY".equals(operator) || "NOT_EMPTY".equals(operator)) {
            return "EMPTY".equals(operator) == empty(left);
        }
        // 合法空值对普通比较均不成立，避免“缺失”被误当成“不等于”。
        if (empty(left)) {
            return false;
        }
        if ("CONTAINS".equals(operator)) {
            return left instanceof List<?> choices ? choices.contains(right) : ((String) left).contains((String) right);
        }
        int order = switch (kind) {
            case "INTEGER", "DECIMAL" -> new BigDecimal((String) left).compareTo(new BigDecimal((String) right));
            case "DATE" -> ((String) left).compareTo((String) right);
            case "DATETIME" -> LocalDateTime.parse((String) left).compareTo(LocalDateTime.parse((String) right));
            default -> left.equals(right) ? 0 : 1;
        };
        return switch (operator) {
            case "EQ" -> order == 0;
            case "NE" -> order != 0;
            case "GT" -> order > 0;
            case "GE" -> order >= 0;
            case "LT" -> order < 0;
            case "LE" -> order <= 0;
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "未知的比较方式");
        };
    }

    static boolean empty(Object value) {
        return value == null || value instanceof String text && text.isBlank() || value instanceof List<?> items && items.isEmpty();
    }
}
