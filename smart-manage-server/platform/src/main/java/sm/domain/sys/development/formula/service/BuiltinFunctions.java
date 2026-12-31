package sm.domain.sys.development.formula.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Function;

import sm.domain.sys.development.formula.contract.FormulaFunction;
import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;

import static sm.domain.sys.development.formula.service.FormulaChecks.check;

final class BuiltinFunctions {
    private BuiltinFunctions() {
    }

    static List<FormulaFunction> list() {
        var amounts = List.of(new Parameter("left", "第一项", "DECIMAL"), new Parameter("right", "第二项", "DECIMAL"));
        return List.of(
                function("concat.v1", "文本拼接", "文本", "按顺序连接两段文字", "TEXT",
                        List.of(new Parameter("prefix", "前段文字", "TEXT"), new Parameter("suffix", "后段文字", "TEXT")), arguments -> arguments.getFirst() + (String) arguments.getLast()),
                function("daysBetween.v1", "计算自然日差", "日期", "同一天返回 0，结束日期不能早于开始日期", "INTEGER",
                        List.of(new Parameter("start", "开始日期", "DATE"), new Parameter("end", "结束日期", "DATE")), arguments -> {
                            long days = ChronoUnit.DAYS.between(LocalDate.parse((String) arguments.getFirst()), LocalDate.parse((String) arguments.getLast()));
                            check(days >= 0, "结束日期不能早于开始日期");
                            return Long.toString(days);
                        }),
                function("add.v1", "相加", "数值", "两项按十进制相加", "DECIMAL", amounts, arguments -> decimal(arguments, 0).add(decimal(arguments, 1)).toPlainString()),
                function("subtract.v1", "相减", "数值", "从第一项扣除第二项", "DECIMAL", amounts, arguments -> decimal(arguments, 0).subtract(decimal(arguments, 1)).toPlainString()),
                function("multiply.v1", "相乘", "数值", "返回未舍入的乘积", "DECIMAL", amounts, arguments -> decimal(arguments, 0).multiply(decimal(arguments, 1)).toPlainString()),
                function("exceeds.v1", "超过标准", "比较", "第一项大于第二项时返回是", "BOOLEAN", amounts, arguments -> decimal(arguments, 0).compareTo(decimal(arguments, 1)) > 0),
                function("multiplyRound.v1", "乘积四舍五入", "数值", "乘积四舍五入至指定小数位数（0 至 18）", "DECIMAL",
                        List.of(new Parameter("quantity", "数量", "DECIMAL"), new Parameter("unitPrice", "单价", "DECIMAL"), new Parameter("scale", "小数位数", "INTEGER")),
                        arguments -> {
                            long scale = Long.parseLong((String) arguments.getLast());
                            check(scale >= 0 && scale <= 18, "小数位数应在 0 至 18 之间");
                            return decimal(arguments, 0).multiply(decimal(arguments, 1)).setScale((int) scale, RoundingMode.HALF_UP).toPlainString();
                        }));
    }

    private static BigDecimal decimal(List<Object> arguments, int index) {
        return new BigDecimal((String) arguments.get(index));
    }

    private static FormulaFunction function(String key, String name, String group, String description, String type, List<Parameter> parameters, Function<List<Object>, Object> body) {
        var signature = new FormulaSignature(key, name, group, description, "BUILTIN", parameters, type, null);
        return new FormulaFunction() {
            @Override
            public FormulaSignature signature() {
                return signature;
            }

            @Override
            public Object apply(List<Object> arguments) {
                return body.apply(arguments);
            }
        };
    }
}
