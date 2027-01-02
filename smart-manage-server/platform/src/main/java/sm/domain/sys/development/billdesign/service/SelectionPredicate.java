package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Function;

import sm.system.time.BusinessTime;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 已按本单上下文解析的条件树。分页前的数据库筛选与保存时逐行复核共用运算符及值类型。 */
record SelectionPredicate(boolean all, List<Test> terms, List<SelectionPredicate> groups) {
    private static final Set<String> NUMBERS = Set.of("INTEGER", "DECIMAL");
    private static final Set<String> WORDS = Set.of("TEXT", "ENUM");

    static boolean unary(String operator) {
        return "EMPTY".equals(operator) || "NOT_EMPTY".equals(operator);
    }

    static boolean supports(String type, String operator) {
        return switch (operator) {
            case "EQ", "NE", "EMPTY", "NOT_EMPTY" -> true;
            case "CONTAINS", "PREFIX" -> "TEXT".equals(type);
            case "LT", "LE", "GT", "GE" -> NUMBERS.contains(type) || "DATE".equals(type) || "DATETIME".equals(type);
            default -> false;
        };
    }

    static boolean compatible(String left, String right) {
        return left.equals(right) || NUMBERS.contains(left) && NUMBERS.contains(right) || WORDS.contains(left) && WORDS.contains(right);
    }

    static boolean literal(String type, String value) {
        if (value == null || value.isBlank() || value.length() > 255 || value.contains("\0")) {
            return false;
        }
        try {
            return switch (type) {
                case "DECIMAL" -> value.matches("-?[0-9]+(\\.[0-9]+)?");
                case "INTEGER" -> value.matches("-?[0-9]+");
                case "BOOLEAN" -> Set.of("true", "false").contains(value);
                case "DATE" -> LocalDate.parse(value).getYear() > 0;
                case "DATETIME" -> BusinessTime.parse(value).getYear() > 0;
                default -> true;
            };
        } catch (java.time.DateTimeException invalid) {
            return false;
        }
    }

    record Test(String attribute, String type, String operator, String expected) {
        boolean test(String actual) {
            boolean empty = BillValues.empty(actual);
            if (unary(operator)) {
                return "EMPTY".equals(operator) == empty;
            }
            if (empty) {
                return false;
            }
            int compared = switch (type) {
                case "INTEGER", "DECIMAL" -> new BigDecimal(actual).compareTo(new BigDecimal(expected));
                case "DATETIME" -> BusinessTime.parse(actual).compareTo(BusinessTime.parse(expected));
                case "DATE" -> LocalDate.parse(actual).compareTo(LocalDate.parse(expected));
                default -> actual.compareTo(expected);
            };
            return switch (operator) {
                case "EQ" -> compared == 0;
                case "NE" -> compared != 0;
                case "PREFIX" -> actual.startsWith(expected);
                case "CONTAINS" -> actual.contains(expected);
                case "GT" -> compared > 0;
                case "GE" -> compared >= 0;
                case "LT" -> compared < 0;
                case "LE" -> compared <= 0;
                default -> throw new IllegalArgumentException("无效比较方式");
            };
        }

        String sql(String column, Function<String, String> bind) {
            check(column != null, "引用属性未开放或无权使用");
            String text = "CAST(" + column + " AS text)";
            // 空白文本和空值同义，非空文本保留原有空格参与比较。
            String expression = "TEXT".equals(type) ? "(CASE WHEN " + text + " ~ '[^[:space:]]' THEN " + text + " END)" : "nullif(" + text + ",'')";
            if (unary(operator)) {
                return expression + ("EMPTY".equals(operator) ? " IS NULL" : " IS NOT NULL");
            }
            var parameter = bind.apply(expected);
            if ("PREFIX".equals(operator)) {
                return "starts_with(" + expression + ", " + parameter + ")";
            }
            if ("CONTAINS".equals(operator)) {
                return "strpos(" + expression + ", " + parameter + ") > 0";
            }
            String comparison = switch (operator) {
                case "EQ" -> "=";
                case "NE" -> "<>";
                case "LT" -> "<";
                case "LE" -> "<=";
                case "GT" -> ">";
                case "GE" -> ">=";
                default -> throw new IllegalArgumentException("无效比较方式");
            };
            String cast = switch (type) {
                case "INTEGER", "DECIMAL" -> "numeric";
                case "DATE" -> "date";
                case "DATETIME" -> "timestamp";
                default -> "text";
            };
            return "CAST(" + expression + " AS " + cast + ") " + comparison + " CAST(" + parameter + " AS " + cast + ")";
        }
    }

    boolean test(Function<String, String> read) {
        for (var term : terms) {
            if (term.test(read.apply(term.attribute())) != all) {
                return !all;
            }
        }
        for (var group : groups) {
            if (group.test(read) != all) {
                return !all;
            }
        }
        return all;
    }

    String sql(Function<String, String> columns, Function<String, String> bind) {
        var parts = new StringJoiner(all ? " AND " : " OR ", "(", ")").setEmptyValue(all ? "TRUE" : "FALSE");
        terms.forEach(term -> parts.add(term.sql(columns.apply(term.attribute()), bind)));
        groups.forEach(group -> parts.add(group.sql(columns, bind)));
        return parts.toString();
    }
}
