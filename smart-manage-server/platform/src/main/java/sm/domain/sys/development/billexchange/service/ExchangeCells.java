package sm.domain.sys.development.billexchange.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

import static sm.domain.sys.development.billexchange.service.ExchangeTemplate.require;

/** Excel 只承载业务文本，引用不接受目标 ID，数值不经过浮点数转换。 */
final class ExchangeCells {
    private ExchangeCells() {
    }

    static List<String> codes(Field field, String text) {
        if (!field.type().startsWith("MULTI_")) {
            return List.of(text);
        }
        var result = new ArrayList<String>();
        var current = new StringBuilder();
        boolean escape = false;
        for (int index = 0; index < text.length(); index++) {
            var item = text.charAt(index);
            if (escape) {
                require(item == '|' || item == '\\', "多选值的转义字符无效");
                current.append(item);
                escape = false;
            } else if (item == '\\') {
                escape = true;
            } else if (item == '|') {
                result.add(current.toString().strip());
                current.setLength(0);
            } else {
                current.append(item);
            }
        }
        require(!escape, "多选值缺少转义内容");
        result.add(current.toString().strip());
        require(result.size() <= 100 && result.stream().noneMatch(String::isBlank) && new HashSet<>(result).size() == result.size(),
                "多选最多 100 项，编码不能为空或重复");
        return result;
    }

    static Object input(Field field, String text, Map<String, String> references) {
        if (field.target() != null) {
            var values = new ArrayList<String>();
            for (var code : codes(field, text)) {
                var id = references.get(code);
                require(id != null, "引用编码不存在、重复或无权使用");
                values.add(id);
            }
            return "MULTI_REFERENCE".equals(field.type()) ? values : values.getFirst();
        }
        try {
            return switch (field.type()) {
                case "TEXT" -> {
                    require(field.maxLength() == null || text.codePointCount(0, text.length()) <= field.maxLength(), "超过字段长度限制");
                    yield text;
                }
                case "BOOLEAN" -> switch (text.toLowerCase(java.util.Locale.ROOT)) {
                    case "true", "是" -> true;
                    case "false", "否" -> false;
                    default -> throw new BizException(ResultEnum.PARAM_ERROR, "请填写是或否");
                };
                case "INTEGER" -> Long.toString(Long.parseLong(text));
                case "DECIMAL" -> {
                    require(text.matches("-?[0-9]+(?:\\.[0-9]+)?"), "请按十进制填写数值");
                    var value = new BigDecimal(text);
                    require(field.scale() == null || value.scale() <= field.scale()
                            && (field.precision() == null || value.signum() == 0 || value.precision() - value.scale() <= field.precision() - field.scale()), "超出数值精度或小数位数");
                    yield value.toPlainString();
                }
                case "DATE" -> LocalDate.parse(text).toString();
                case "DATETIME" -> BusinessTime.parse(text).toString();
                case "ENUM", "MULTI_ENUM" -> {
                    var codes = codes(field, text);
                    for (var code : codes) {
                        require(field.options().stream().anyMatch(option -> code.equals(option.value()) && !option.disabled()), "请填写有效枚举编码");
                    }
                    yield "ENUM".equals(field.type()) ? codes.getFirst() : codes;
                }
                default -> throw new BizException(ResultEnum.PARAM_ERROR, "字段类型不支持导入");
            };
        } catch (DateTimeParseException | NumberFormatException invalid) {
            throw new BizException(ResultEnum.PARAM_ERROR, "日期或数值格式错误");
        }
    }

    static String output(Field field, BillDocument.Data data) {
        if (data == null || data.values().get(field.key()) == null) {
            return "";
        }
        var value = data.values().get(field.key());
        if (field.target() != null) {
            var items = data.references().getOrDefault(field.key(), List.of());
            var codes = new ArrayList<String>();
            for (var item : items) {
                require(item.number() != null && !item.number().isBlank(), "有引用已失效或不可见，请核对：" + field.name());
                codes.add(item.number());
            }
            require(codes.size() == (value instanceof List<?> list ? list.size() : 1), "引用编码不完整，请核对：" + field.name());
            return value instanceof List<?> ? join(codes) : codes.getFirst();
        }
        if (value instanceof List<?> values) {
            return join(values);
        }
        if (value instanceof Boolean state) {
            return state ? "是" : "否";
        }
        return "DATETIME".equals(field.type()) ? BusinessTime.format(BusinessTime.parse(value.toString())) : value.toString();
    }

    private static String join(List<?> values) {
        return values.stream().map(item -> item.toString().replace("\\", "\\\\").replace("|", "\\|")).collect(Collectors.joining("|"));
    }
}
