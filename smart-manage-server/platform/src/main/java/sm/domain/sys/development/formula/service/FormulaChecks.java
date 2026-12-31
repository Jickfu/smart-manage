package sm.domain.sys.development.formula.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

final class FormulaChecks {
    private static final Set<String> TYPES = Set.of("TEXT", "INTEGER", "DECIMAL", "BOOLEAN", "DATE", "DATETIME");
    private FormulaChecks() {
    }

    static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    static void signature(FormulaSignature item) {
        check(item != null && item.key() != null && item.key().length() <= 120 && item.key().matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*\\.v[1-9][0-9]{0,8}"), "函数版本键无效");
        check(text(item.name(), 80) && text(item.group(), 40) && (item.description() == null || item.description().length() <= 500), "请核对函数名称、分类和说明");
        check(type(item.returnType()) && item.parameters() != null && !item.parameters().isEmpty() && item.parameters().size() <= 16, "请核对返回类型，函数应有 1 至 16 个参数");
        var keys = new HashSet<String>();
        for (var parameter : item.parameters()) {
            check(parameter != null && text(parameter.name(), 40) && type(parameter.type()) && parameter.key() != null
                    && parameter.key().matches("[A-Za-z][A-Za-z0-9_]{0,39}") && !Set.of("true", "false").contains(parameter.key()) && keys.add(parameter.key()), "参数名、类型或编码无效，编码不能重复或使用布尔常量");
        }
    }

    private static boolean type(String value) {
        return value != null && TYPES.contains(value);
    }

    private static boolean text(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit;
    }

    static boolean arguments(FormulaSignature signature, List<Object> values) {
        check(values != null && values.size() == signature.parameters().size(), signature.name() + "的参数数量不正确");
        for (int index = 0; index < values.size(); index++) {
            var parameter = signature.parameters().get(index);
            value(parameter.type(), values.get(index), parameter.name());
        }
        return values.stream().noneMatch(java.util.Objects::isNull);
    }

    static void value(String type, Object value, String name) {
        if (value == null) {
            return;
        }
        if ("BOOLEAN".equals(type)) {
            check(value instanceof Boolean, name + "需要布尔值");
            return;
        }
        check(value instanceof String text && !text.contains("\0"), name + "请使用无损文本");
        String text = (String) value;
        check(text.length() <= 65536, name + "内容过长");
        try {
            boolean valid = switch (type) {
                case "TEXT" -> true;
                case "DATE" -> text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && LocalDate.parse(text).getYear() > 0;
                case "DATETIME" -> text.length() <= 32 && text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T.*") && LocalDateTime.parse(text).getYear() > 0;
                case "INTEGER" -> {
                    check(text.length() <= 32 && text.matches("-?[0-9]+"), name + "需要整数");
                    Long.parseLong(text);
                    yield true;
                }
                case "DECIMAL" -> text.length() <= 128 && text.matches("-?[0-9]+(?:\\.[0-9]+)?");
                default -> false;
            };
            check(valid, name + "取值与类型不符");
        } catch (DateTimeParseException | NumberFormatException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, name + "超出有效范围");
        }
    }
}
