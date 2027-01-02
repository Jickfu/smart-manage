package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Binding;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillFieldChecks.choice;
import static sm.domain.sys.development.billdesign.service.BillFieldChecks.multiple;

/** 命令只接受完整业务字段。先核对分录归属和各行值，再从可信明细重算单头合计。 */
final class BillValues {
    private BillValues() {
    }

    static BillRowRules.Context context(BillDefinitionForm model, BillSaveForm form, boolean submit, long userId) {
        // 只采信已发布、已启用的清空动作。分录共用绑定清单，触发字段的值仍按每行独立核对。
        var clearTriggers = model.plugins().stream().filter(binding -> Boolean.TRUE.equals(binding.enabled()) && "form.change".equals(binding.event()) && "clearValue".equals(binding.key()))
                .collect(Collectors.groupingBy(binding -> binding.bindings().get("target"), Collectors.mapping(Binding::triggerId, Collectors.toSet())));
        // 资料保存直接生效，枚举和引用不能沿用单据暂存时保留停用项的例外。
        return new BillRowRules.Context(userId, form.expectedOrgId(), form.bizDate(), submit || model.hasMasterData(), clearTriggers);
    }

    static BillSaveForm prepare(BillDefinitionForm model, BillSaveForm form, boolean submit, long userId, BillRecordVO previous, BillReferences references) {
        if (model.hasMasterData()) {
            check(!submit && form.bizDate() == null, "基础资料不支持业务日期或提交");
            if (model.numbering() != null) {
                // 自动编码只在实际写入时分配。已存资料可回传原编码，切换规则也不重编。
                check(form.number() == null || previous != null && form.number().equals(previous.number()), "自动编码不能手工指定或修改");
            } else {
                String number = form.number() == null ? "" : form.number().strip();
                check(!number.isEmpty() && number.codePointCount(0, number.length()) <= 64 && !number.contains("\0"), "请填写基础资料编码（最多64字）");
                check(previous == null || number.equals(previous.number()), "基础资料编码保存后不能修改");
            }
            check(form.parentId() == null || model.masterData().tree() && form.parentId() > 0, "请核对基础资料上级标识");
        } else {
            check(form.number() == null && form.parentId() == null, "单据不能指定编码或上级资料");
            check(form.bizDate() != null && form.bizDate().getYear() > 0 && form.bizDate().getYear() <= 9999, "请填写正确的业务日期");
        }
        check(form.id() == null ? form.version() == null : form.id() > 0 && form.version() != null && form.version() >= 0, "请核对单据标识和版本");
        check(form.entries() != null && form.entries().size() == model.entities().size() - 1, "请提交全部分录");
        BillEntryLinks.checkRows(model, form, previous);
        var context = context(model, form, submit, userId);
        var defaults = new BillReferenceDefaults(model, context, references);
        boolean compute = BillSelectionPlan.extended(model) || model.rules() != null && model.rules().stream().anyMatch(rule -> rule.enabled() && "ASSIGN".equals(rule.action()));
        Map<String, List<BillSaveForm.Row>> entries = new LinkedHashMap<>();
        for (var entity : model.entities().subList(1, model.entities().size())) {
            var rows = form.entries().get(entity.key());
            check(rows != null && rows.size() <= 100, "每个分录最多100行");
            var existing = previous == null ? new HashMap<Long, Map<String, Object>>() : previous.entries().get(entity.key()).stream().collect(Collectors.toMap(BillRecordVO.Row::id, BillRecordVO.Row::values));
            List<BillSaveForm.Row> prepared = new ArrayList<>();
            if (compute) {
                rows = rows.stream().map(row -> row == null ? null : row.withValues(derivedInputs(model, entity, row.values()))).toList();
            }
            for (var row : compute ? rows : defaults.fill(entity, rows)) {
                check(row != null, "分录行不能为空");
                var old = row.id() == null ? null : existing.remove(row.id());
                check(row.id() == null || old != null, "明细行重复或不属于当前单据");
                prepared.add(row.withValues(BillRowRules.prepare(entity, row.values(), old, context, compute)));
            }
            entries.put(entity.key(), prepared);
        }
        var head = model.entities().getFirst();
        check(form.values() != null && form.values().size() <= head.fields().size(), "请提交完整的" + head.name() + "字段");
        // 引用可能按单头合计过滤，先覆盖外部传入的合计，候选筛选与最终写入使用相同的可信值。
        var headValues = new LinkedHashMap<>(compute ? derivedInputs(model, head, form.values()) : form.values());
        headValues.putAll(sums(model, entries));
        BillDataPolicies.initializeOwner(model, userId, headValues, previous);
        var input = compute ? headValues : defaults.fill(head, List.of(new BillSaveForm.Row(form.id(), headValues))).getFirst().values();
        var values = BillRowRules.prepare(head, input, previous == null ? null : previous.values(), context, compute);
        return form.withData(values, entries);
    }

    // 派生字段的值由服务端生成，不能使用旧客户端或其他入口传来的临时结果。
    private static Map<String, Object> derivedInputs(BillDefinitionForm model, BillDefinitionForm.Section entity, Map<String, Object> inputs) {
        check(inputs != null, "缺少字段集合");
        var values = new LinkedHashMap<>(inputs);
        for (var field : entity.fields()) {
            if (BillRulePlan.calculated(model, field.id())) {
                values.put(field.key(), null);
            }
        }
        return values;
    }

    /** 写前插件和计算均已完成，核对最终单头与每行约束。 */
    static void verify(BillDefinitionForm model, BillSaveForm command, boolean submit) {
        for (var entity : model.entities().subList(1, model.entities().size())) {
            int index = 0;
            for (var row : command.entries().get(entity.key())) {
                index++;
                try {
                    BillRowRules.verify(entity, row.values(), submit);
                } catch (BizException failure) {
                    throw new BizException(ResultEnum.PARAM_ERROR, entity.name() + "第" + index + "行 / " + failure.getMsg());
                }
            }
        }
        if (submit) {
            BillEntryLinks.verifyQuantities(model, command);
        }
        sums(model, command.entries()).forEach((key, value) -> check(value.equals(command.values().get(key)), "明细合计不可改写"));
        BillRowRules.verify(model.entities().getFirst(), command.values(), submit || model.hasMasterData());
    }

    static Map<String, Object> sums(BillDefinitionForm model, Map<String, List<BillSaveForm.Row>> entries) {
        Map<String, Object> totals = new HashMap<>();
        for (var target : model.entities().getFirst().fields()) {
            if (target.rules() == null || target.rules().sumFieldId() == null) {
                continue;
            }
            for (var entity : model.entities().subList(1, model.entities().size())) {
                for (var source : entity.fields()) {
                    if (source.id().equals(target.rules().sumFieldId())) {
                        totals.put(target.key(), sum(entries.get(entity.key()), source));
                    }
                }
            }
        }
        return totals;
    }

    static String sum(List<BillSaveForm.Row> rows, Field source) {
        return rows.stream().map(row -> row.values().get(source.key())).filter(Objects::nonNull)
                .map(value -> new BigDecimal((String) value)).reduce(BigDecimal.ZERO, BigDecimal::add).stripTrailingZeros().toPlainString();
    }

    static boolean empty(Object value) {
        return value == null || value instanceof String text && text.isBlank() || value instanceof List<?> items && items.isEmpty();
    }

    static int compare(Field field, String left, String right) {
        return compare(field.type(), left, right);
    }

    static int compare(String type, String left, String right) {
        return switch (type) {
            case "DATE" -> left.compareTo(right);
            case "DATETIME" -> BusinessTime.parse(left).compareTo(BusinessTime.parse(right));
            default -> new BigDecimal(left).compareTo(new BigDecimal(right));
        };
    }

    static boolean valid(Field field, Object value) {
        return valid(field, value, null);
    }

    /** 停用的枚举值只允许原行暂存时保留，不能新增或通过插件重新写入。 */
    static boolean valid(Field field, Object value, Object retained) {
        var rules = field.rules();
        if (multiple(field)) {
            if (!(value instanceof List<?> items) || items.size() > BillFieldChecks.MAX_CHOICES
                    || rules != null && (rules.minCount() != null && items.size() < rules.minCount() || rules.maxCount() != null && items.size() > rules.maxCount())) {
                return false;
            }
            var seen = new HashSet<String>();
            for (var item : items) {
                if (!(item instanceof String text) || !seen.add(text) || !member(field, text, retained instanceof List<?> old && old.contains(text))) {
                    return false;
                }
            }
            return true;
        }
        if ("BOOLEAN".equals(field.type())) {
            return value instanceof Boolean;
        }
        if (!(value instanceof String text) || text.contains("\0")) {
            return false;
        }
        if ("TEXT".equals(field.type())) {
            return textLengthIssue(field, text) == null;
        }
        if (choice(field)) {
            return member(field, text, text.equals(retained));
        }
        if (text.length() > 32) {
            return false;
        }
        try {
            return switch (field.type()) {
                case "DATETIME" -> BusinessTime.parse(text).getNano() == 0;
                case "DATE" -> text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && LocalDate.parse(text).getYear() > 0;
                case "INTEGER" -> {
                    Long.parseLong(text);
                    yield text.matches("-?[0-9]+");
                }
                case "BASIC", "USER", "ORG", "REFERENCE" -> id(text);
                case "DECIMAL" -> {
                    if (!text.matches("-?[0-9]+(?:\\.[0-9]+)?")) {
                        yield false;
                    }
                    var decimal = new BigDecimal(text);
                    int scale = Objects.requireNonNullElse(field.scale(), 2);
                    yield decimal.scale() <= scale && (decimal.signum() == 0 || decimal.precision() - decimal.scale() <= Objects.requireNonNullElse(field.precision(), 16) - scale);
                }
                default -> false;
            };
        } catch (NumberFormatException | DateTimeParseException failure) {
            return false;
        }
    }

    static String textLengthIssue(Field field, String text) {
        int length = text.codePointCount(0, text.length());
        int maximum = Objects.requireNonNullElse(field.maxLength(), 255);
        Integer minimum = field.rules() == null ? null : field.rules().minLength();
        if (length > maximum) {
            return field.name() + "最多填写 " + maximum + " 个字符";
        }
        return length > 0 && minimum != null && length < minimum ? field.name() + "最少填写 " + minimum + " 个字符" : null;
    }

    static boolean member(Field field, String value, boolean retained) {
        return choice(field) ? field.options().stream().anyMatch(option -> option.value().equals(value) && (retained || !Boolean.TRUE.equals(option.disabled()))) : id(value);
    }

    private static boolean id(String text) {
        try {
            return text.length() <= 19 && text.matches("[1-9][0-9]*") && Long.parseLong(text) > 0;
        } catch (NumberFormatException failure) {
            return false;
        }
    }
}
