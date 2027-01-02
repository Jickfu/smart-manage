package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Usage;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm.Quantity;
import sm.domain.sys.development.billconversion.model.vo.PushOptionVO.QuantityEntry;
import sm.domain.sys.development.billconversion.model.vo.PushOptionVO.QuantityRow;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Entry;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillLookup;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 手工和流程使用同一份源行筛选与可用量。选择时只读，保存时由行关联在源单和规则锁内复核。 */
@Component
@RequiredArgsConstructor
class PushQuantities {
    private static final Pattern DECIMAL = Pattern.compile("(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?");
    private final PushQuantityLedger ledger;

    record Line(BillDocument.Row row, int position, BigDecimal original, BigDecimal used) {
        BigDecimal remaining() {
            return original.subtract(used);
        }
    }

    record Group(ConversionCompiler.Detail detail, List<Line> lines) {
        String id() {
            return detail.rows().source().id();
        }

        QuantityEntry option() {
            var source = detail.rows().source();
            var target = detail.target();
            var field = detail.sourceQuantity();
            var rows = lines.stream().map(line -> new QuantityRow(line.row().id(), line.position(), label(source, line.row()),
                    text(line.original()), text(line.used()), text(line.remaining()))).toList();
            return new QuantityEntry(source.id(), source.name(), target.id(), target.name(), field.name(), detail.quantityPrecision(), detail.quantityScale(), rows);
        }

        private static String text(BigDecimal amount) {
            return amount.stripTrailingZeros().toPlainString();
        }

        // 只从网关已授权的投影中取第一项可读摘要，失效引用不回显 ID。
        private static String label(Entry source, BillDocument.Row row) {
            for (var field : source.fields()) {
                var references = row.data().references().get(field.key());
                if (references != null && !references.isEmpty() && references.getFirst().available()) {
                    var reference = references.getFirst();
                    return reference.name() == null ? reference.number() : reference.name();
                }
                if ("TEXT".equals(field.type()) && row.data().values().get(field.key()) instanceof String value && !value.isBlank()) {
                    return value.length() <= 80 ? value : value.substring(0, 80) + "…";
                }
            }
            return "";
        }
    }

    List<Group> groups(ConversionCompiler.Plan plan, String targetKey, BillDocument source, List<Usage> usages, LocalDate date) {
        return groups(plan, targetKey, source, usages, date, new HashMap<>());
    }

    // 同一次选单中多条规则可共用目标字段授权，执行与落库复核各自重新读取。
    List<Group> groups(ConversionCompiler.Plan plan, String targetKey, BillDocument source, List<Usage> usages, LocalDate date, Map<String, BillLookup> targets) {
        var usedByEntry = ledger.used(plan, targetKey, usages, targets);
        var groups = new ArrayList<Group>();
        for (var detail : plan.details().values()) {
            if (detail.sourceQuantity() == null) {
                continue;
            }
            var entry = detail.rows().source();
            var used = usedByEntry.get(entry.id());
            var positions = new HashMap<Long, Integer>();
            var sourceRows = source.entries().get(entry.key());
            check(sourceRows != null, "源分录不存在或不可读");
            for (var row : sourceRows) {
                positions.put(row.id(), positions.size() + 1);
            }
            var lines = new ArrayList<Line>();
            for (var row : plan.eligible(source, date, detail.target().id())) {
                var line = new Line(row, positions.get(row.id()), detail.quantity(row), used.getOrDefault(row.id(), BigDecimal.ZERO));
                check(line.remaining().signum() >= 0, "源行数量小于已推量，请先核对上下游单据");
                lines.add(line);
            }
            groups.add(new Group(detail, lines));
        }
        return groups;
    }

    /** 同一请求重放按最初的行与数值比对，不能按改量后的目标或当前剩余量重算。 */
    static Map<String, Map<Long, BigDecimal>> normalize(List<Quantity> input) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        // 规则最多八个分录，每个分录最多一百行。
        check(input.size() <= 800, "下推行数超出上限");
        var selected = new LinkedHashMap<String, Map<Long, BigDecimal>>();
        for (var item : input) {
            check(item != null && item.sourceEntryId() != null && !item.sourceEntryId().isBlank() && item.sourceRowId() > 0, "请核对选择的源行");
            var value = item.quantity();
            var amount = amount(value);
            var rows = selected.computeIfAbsent(item.sourceEntryId(), ignored -> new LinkedHashMap<>());
            check(rows.putIfAbsent(item.sourceRowId(), amount) == null, "同一源行不能重复选择");
        }
        return selected;
    }

    static Map<String, Map<Long, BigDecimal>> manual(List<Group> groups, List<Quantity> input) {
        var selected = normalize(input);
        if (groups.isEmpty()) {
            check(selected.isEmpty(), "整单下推不能指定分录数量");
            return selected;
        }
        check(!selected.isEmpty(), "请至少选择一条可推的源行");
        var entries = groups.stream().collect(Collectors.toMap(Group::id, Function.identity()));
        selected.forEach((key, rows) -> {
            var group = entries.get(key);
            check(group != null, "所选源分录不在规则的数量控制范围");
            var eligible = group.lines().stream().collect(Collectors.toMap(line -> line.row().id(), Function.identity()));
            rows.forEach((id, quantity) -> {
                var line = eligible.get(id);
                check(line != null, "源行不存在或不符合当前规则");
                group.detail().checkAmount(quantity);
                check(quantity.compareTo(line.remaining()) <= 0, "第" + line.position() + "行本次数量超过剩余可推量");
            });
        });
        return selected;
    }

    static Map<String, Map<Long, BigDecimal>> remaining(List<Group> groups) {
        var selected = new LinkedHashMap<String, Map<Long, BigDecimal>>();
        for (var group : groups) {
            var quantities = new LinkedHashMap<Long, BigDecimal>();
            for (var line : group.lines()) {
                if (line.remaining().signum() > 0) {
                    quantities.put(line.row().id(), line.remaining().stripTrailingZeros());
                }
            }
            if (!quantities.isEmpty()) {
                selected.put(group.id(), quantities);
            }
        }
        check(groups.isEmpty() || !selected.isEmpty(), "当前规则没有剩余可推数量");
        return selected;
    }

    static BigDecimal amount(String value) {
        check(value != null && value.length() <= 64 && DECIMAL.matcher(value).matches(), "请按十进制填写本次数量");
        var amount = new BigDecimal(value).stripTrailingZeros();
        check(amount.signum() > 0, "本次数量必须大于零");
        return amount;
    }
}
