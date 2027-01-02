package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

import sm.domain.sys.development.billdesign.model.form.BillActionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillActionResultVO.Change;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO.Parameter;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 受控的追加子行操作。按已持久化父行标识分配，绝不按名称或列表位置匹配。 */
record BillRemainingPlan(Section parent, Section child, Field quantity, Field date, Field allocated, Field targetDate) {
    static final String KEY = "fillRemaining.v1";
    private static final List<String> QUANTITIES = List.of("INTEGER", "DECIMAL");
    static final BillCatalogVO.Command COMMAND = new BillCatalogVO.Command(KEY, "按剩余量补齐交货计划",
            List.of(new Parameter("quantity", "父行数量", QUANTITIES), new Parameter("allocated", "计划数量", QUANTITIES),
                    new Parameter("date", "父行交期", List.of("DATE")), new Parameter("targetDate", "计划日期", List.of("DATE"))),
            List.of("allocated", "targetDate"), List.of("command.execute"), true);

    static BillRemainingPlan bind(BillDefinitionForm model, BillActionForm command) {
        var fields = command.bindings();
        check(fields.keySet().equals(Set.of("quantity", "date", "allocated", "targetDate")), "请完整配置父行和计划字段");
        var child = model.entities().stream().filter(entity -> entity.parentEntryId() != null
                && fields.get("quantity").equals(entity.parentQuantityFieldId()) && fields.get("allocated").equals(entity.quantityFieldId())).findFirst().orElse(null);
        check(child != null, "父行数量与计划数量必须来自同一组父子分录的计量字段");
        var parent = model.entities().stream().filter(entity -> entity.id().equals(child.parentEntryId())).findFirst().orElseThrow();
        var plan = new BillRemainingPlan(parent, child, require(parent, fields.get("quantity"), QUANTITIES), require(parent, fields.get("date"), List.of("DATE")),
                require(child, fields.get("allocated"), QUANTITIES), require(child, fields.get("targetDate"), List.of("DATE")));
        for (var target : List.of(plan.allocated(), plan.targetDate())) {
            check(BillFieldChecks.acceptsDraftValue(target) && !BillRulePlan.calculated(model, target.id())
                    && (target.rules() == null || target.rules().visibleWhen() == null && target.rules().readOnlyWhen() == null), "计划字段不可回填：" + target.name());
        }
        return plan;
    }

    private static Field require(Section section, String id, List<String> types) {
        var field = section.fields().stream().filter(item -> item.id().equals(id) && types.contains(item.type())).findFirst().orElse(null);
        check(field != null, "请核对数量和日期字段的类型及所属分录：" + section.name());
        return field;
    }

    void append(BillRuntimeReader.Access access, BillSaveForm form, List<String> locked, List<Change> changes) {
        check(!locked.contains(allocated.id()) && !locked.contains(targetDate.id()), "计划字段受来源单据保护");
        var plans = new ArrayList<>(form.entries().get(child.key()));
        var totals = new HashMap<Long, BigDecimal>();
        for (int index = 0; index < plans.size(); index++) {
            var row = plans.get(index);
            totals.merge(row.parentRowId(), amount(row, allocated, child.name() + "第" + (index + 1) + "行"), BigDecimal::add);
        }
        var parents = form.entries().get(parent.key());
        for (int index = 0; index < parents.size(); index++) {
            var row = parents.get(index);
            String location = parent.name() + "第" + (index + 1) + "行";
            var remainder = amount(row, quantity, location).subtract(totals.getOrDefault(row.id(), BigDecimal.ZERO));
            check(remainder.signum() >= 0, location + "的计划量超过" + quantity.name());
            if (remainder.signum() == 0) {
                continue;
            }
            String text = remainder.stripTrailingZeros().toPlainString();
            var due = row.values().get(date.key());
            check(due != null && BillValues.valid(targetDate, due), location + "的" + date.name() + "未填写或不可用");
            check(BillValues.valid(allocated, text), location + "的剩余量不符合" + allocated.name() + "精度");
            var values = new LinkedHashMap<String, Object>();
            values.put(allocated.key(), text);
            values.put(targetDate.key(), due);
            // 与普通新增行一致，缺省列区分空值和待初始化的默认值。
            plans.add(new BillSaveForm.Row(null, MetadataBillOperations.newRow(access, child, values), null, null, row.id(), null));
            changes.add(new Change(child.name(), index + 1, plans.size(), allocated.name(), text, true));
            changes.add(new Change(child.name(), index + 1, plans.size(), targetDate.name(), due, true));
        }
        form.entries().put(child.key(), plans);
    }

    private static BigDecimal amount(BillSaveForm.Row row, Field field, String location) {
        var value = row.values().get(field.key());
        check(value != null && BillValues.valid(field, value), location + "的" + field.name() + "未填写或不可用");
        var amount = new BigDecimal(value.toString());
        check(amount.signum() > 0, location + "的" + field.name() + "须大于零");
        return amount;
    }
}
