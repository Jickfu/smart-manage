package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 子表仍由整单持有。所属父行通过持久化 ID 或本次新增行键关联，与行序和字段值无关。 */
final class BillEntryLinks {
    private BillEntryLinks() {
    }

    static Section parent(BillDefinitionForm model, Section child) {
        var parent = model.entities().stream().filter(item -> item.id().equals(child.parentEntryId())).findFirst().orElse(null);
        check(parent != null && parent.parentEntryId() == null && !"head".equals(parent.key()) && model.entities().indexOf(parent) < model.entities().indexOf(child),
                "子分录只能关联同一单据中排在它之前的一级分录");
        return parent;
    }

    static void definition(BillDefinitionForm model) {
        for (var section : model.entities()) {
            if (section.parentEntryId() == null) {
                check(section.parentQuantityFieldId() == null && section.quantityFieldId() == null, "请先选择父分录再设置数量核对");
                continue;
            }
            var parent = parent(model, section);
            if (section.parentQuantityFieldId() != null || section.quantityFieldId() != null) {
                var subject = quantity(parent, section.parentQuantityFieldId());
                var allocation = quantity(section, section.quantityFieldId());
                check(subject.type().equals(allocation.type()) && ("INTEGER".equals(subject.type())
                        || Objects.requireNonNullElse(subject.scale(), 2).equals(Objects.requireNonNullElse(allocation.scale(), 2))),
                        "父子分录的核对数量须有相同的类型和小数位数");
            }
        }
    }

    private static Field quantity(Section section, String id) {
        var field = section.fields().stream().filter(item -> item.id().equals(id)).findFirst().orElse(null);
        check(field != null && Set.of("INTEGER", "DECIMAL").contains(field.type()), "请为“" + section.name() + "”选择有效的整数或小数数量字段");
        return field;
    }

    static void checkRows(BillDefinitionForm model, BillSaveForm form, BillRecordVO previous) {
        var assigned = new HashSet<String>();
        for (var section : model.entities().subList(1, model.entities().size())) {
            var rows = form.entries().get(section.key());
            check(rows != null && rows.size() <= 100 && rows.stream().allMatch(Objects::nonNull), "请提交完整的分录，每个分录最多100行");
            for (var row : rows) {
                if (row.clientKey() != null) {
                    check(row.id() == null && row.clientKey().matches("[A-Za-z0-9_-]{1,80}") && assigned.add(row.clientKey()), "新增行标识无效或重复");
                }
                if (section.parentEntryId() == null) {
                    check(row.parentRowId() == null && row.parentRowKey() == null, "一级分录不能指定父行");
                }
            }
            if (section.parentEntryId() == null) {
                continue;
            }
            var parents = form.entries().get(parent(model, section).key());
            var original = previous == null ? Map.<Long, BillRecordVO.Row>of() : previous.entries().get(section.key()).stream().collect(Collectors.toMap(BillRecordVO.Row::id, item -> item));
            for (var row : rows) {
                check((row.parentRowId() == null) != (row.parentRowKey() == null)
                        && parents.stream().anyMatch(item -> belongs(row, item)), section.name() + "的父行缺失或不属于该单据");
                if (row.id() != null) {
                    var existing = original.get(row.id());
                    check(existing != null && Objects.equals(existing.parentRowId(), row.parentRowId()), "已有子分录不能改挂其他父行");
                }
            }
        }
    }

    static boolean belongs(BillSaveForm.Row child, BillSaveForm.Row parent) {
        return child.parentRowId() == null ? child.parentRowKey() != null && child.parentRowKey().equals(parent.clientKey()) : child.parentRowId().equals(parent.id());
    }

    /** 按父行独立结算，不能用整单合计抵消不同父行的超量和短缺。暂存可留待补齐。 */
    static void verifyQuantities(BillDefinitionForm model, BillSaveForm command) {
        for (var child : model.entities()) {
            if (child.quantityFieldId() == null) {
                continue;
            }
            var parent = parent(model, child);
            var expected = quantity(parent, child.parentQuantityFieldId());
            var amount = quantity(child, child.quantityFieldId());
            var children = command.entries().get(child.key());
            int line = 0;
            for (var row : command.entries().get(parent.key())) {
                line++;
                var total = BigDecimal.ZERO;
                for (var item : children) {
                    if (belongs(item, row)) {
                        total = total.add(positive(item, amount));
                    }
                }
                check(total.compareTo(positive(row, expected)) == 0, parent.name() + "第" + line + "行 / " + child.name() + "的" + amount.name() + "合计必须等于父行" + expected.name());
            }
        }
    }

    private static BigDecimal positive(BillSaveForm.Row row, Field quantity) {
        var value = row.values().get(quantity.key());
        check(value != null, "请填写" + quantity.name());
        var number = new BigDecimal(value.toString());
        check(number.signum() > 0, quantity.name() + "必须大于零");
        return number;
    }
}
