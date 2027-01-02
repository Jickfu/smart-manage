package sm.domain.sys.development.billexchange.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Existing;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Input;
import sm.domain.sys.development.billexchange.model.vo.BillImportResultVO;
import sm.domain.sys.development.billexchange.service.ExchangeTemplate.Binding;
import sm.system.excel.ExcelDataRow;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billexchange.service.ExchangeTemplate.require;

/** 一次调用对应一个文件。按组组装完整单据，资料按父子依赖写入，整批由上层事务提交。 */
final class ExchangeImport {
    private final BillExchangeGateway.Session session;
    private final long orgId;
    private final List<Binding> columns;
    private final Map<String, Map<String, String>> references = new HashMap<>();
    private final Map<String, String> titles = new HashMap<>();
    private final Map<String, List<Binding>> byEntity = new LinkedHashMap<>();
    private final boolean initialization;
    private int skipped;

    int skipped() {
        return skipped;
    }

    ExchangeImport(BillExchangeGateway.Session session, long orgId, List<Binding> columns, boolean initialization) {
        this.session = session;
        this.orgId = orgId;
        this.columns = columns;
        this.initialization = initialization;
        if (initialization) {
            require(session.definition().masterData() != null && !session.automaticNumber(), "初始化请选择使用手工编码的基础资料");
        }
        for (var column : columns) {
            titles.put(column.key(), column.title());
            if (column.field() != null) {
                byEntity.computeIfAbsent(column.entity(), ignored -> new ArrayList<>()).add(column);
            }
        }
    }

    private record Item(int row, String number, String parent, BillDraft draft) {
    }

    BillImportResultVO execute(List<ExcelDataRow> rows, boolean preview) {
        require(!rows.isEmpty() && rows.size() <= ExchangeTemplate.IMPORT_LIMIT, "每次导入 1 至 " + ExchangeTemplate.IMPORT_LIMIT + " 行数据");
        resolveReferences(rows);
        var groups = new LinkedHashMap<String, List<ExcelDataRow>>();
        for (var row : rows) {
            var group = cell(row, ExchangeTemplate.GROUP);
            var key = group == null ? "row:" + row.rowNumber() : "group:" + group;
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
        }
        var errors = new ArrayList<String>();
        var warnings = new LinkedHashSet<String>();
        var items = new ArrayList<Item>();
        var numbers = new HashSet<String>();
        var required = new HashSet<String>();
        for (var group : groups.values()) {
            try {
                var item = item(group);
                if (item.number() != null) {
                    require(numbers.add(item.number()), "文件内资料编码重复");
                    required.add(item.number());
                }
                if (item.parent() != null) {
                    required.add(item.parent());
                }
                items.add(item);
            } catch (BizException failure) {
                issue(preview, group.getFirst().rowNumber(), failure, errors);
            }
        }
        var existing = required.isEmpty() ? Map.<String, Existing>of() : session.existing(required);
        var resolved = new HashMap<String, Long>();
        var ready = new ArrayDeque<Item>();
        var waiting = new LinkedHashMap<String, List<Item>>();
        for (var item : items) {
            if (item.parent() != null && numbers.contains(item.parent())) {
                waiting.computeIfAbsent(item.parent(), ignored -> new ArrayList<>()).add(item);
            } else {
                ready.add(item);
            }
        }
        // 父节点处理成功才释放其直接下级。倒序文件只遍历一次，预检不制造虚拟数据库标识。
        while (!ready.isEmpty()) {
            var item = ready.removeFirst();
            try {
                Long parentId = parent(item, existing, resolved);
                var input = new Input(item.draft(), item.number(), parentId);
                var previous = item.number() == null ? null : existing.get(item.number());
                Long id = null;
                if (previous != null) {
                    require(initialization, "编码已存在，导入仅支持新增");
                    var candidate = session.preview(input);
                    require(previous.enabled() && (item.parent() == null || parentId != null) && Objects.equals(parentId, previous.parentId())
                            && candidate.skipped().isEmpty() && equivalent(previous, candidate), "已有资料与文件内容不一致、已停用或无法完整校验，请人工核对");
                    skipped++;
                    id = previous.id();
                } else if (preview) {
                    warnings.addAll(session.preview(input).skipped());
                } else {
                    id = session.create(input);
                }
                if (item.number() != null) {
                    resolved.put(item.number(), id);
                    var children = waiting.remove(item.number());
                    if (children != null) {
                        ready.addAll(children);
                    }
                }
            } catch (BizException failure) {
                issue(preview, item.row(), failure, errors);
            }
        }
        for (var children : waiting.values()) {
            for (var child : children) {
                issue(preview, child.row(), new BizException(ResultEnum.PARAM_ERROR, "上级资料存在循环或未通过校验"), errors);
            }
        }
        var total = groups.size();
        if (!preview) {
            return committed(total, skipped);
        }
        if (skipped > 0) {
            warnings.add(reused(skipped));
        }
        return new BillImportResultVO(false, List.of(), total, total - errors.size(), errors.size(), errors, List.copyOf(warnings));
    }

    private Long parent(Item item, Map<String, Existing> existing, Map<String, Long> resolved) {
        if (item.parent() == null) {
            return null;
        }
        if (resolved.containsKey(item.parent())) {
            return resolved.get(item.parent());
        }
        var target = existing.get(item.parent());
        require(target != null && target.enabled(), "上级编码不存在、已停用或不可见");
        return target.id();
    }

    private boolean equivalent(Existing previous, BillExchangeGateway.Preview candidate) {
        for (var field : session.definition().fields()) {
            if (!candidate.values().containsKey(field.key())) {
                continue;
            }
            var before = previous.values().get(field.key());
            var after = candidate.values().get(field.key());
            if (Objects.equals(before, after)) {
                continue;
            }
            if (before instanceof String left && after instanceof String right && Set.of("DECIMAL", "INTEGER").contains(field.type())
                    && new BigDecimal(left).compareTo(new BigDecimal(right)) == 0) {
                continue;
            }
            if (before instanceof List<?> list && list.isEmpty() && after == null) {
                continue;
            }
            return false;
        }
        return true;
    }

    private static void issue(boolean preview, int row, BizException failure, List<String> errors) {
        if (failure.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
            throw failure;
        }
        String message = "第 " + row + " 行所在记录，" + failure.getMsg();
        if (!preview) {
            throw new BizException(ResultEnum.PARAM_ERROR, message, failure);
        }
        errors.add(message);
    }

    private static String reused(int skipped) {
        return "已有 " + skipped + " 条相同资料，沿用原记录";
    }

    static BillImportResultVO committed(int total, int skipped) {
        return new BillImportResultVO(false, List.of(total == 1 ? "1" : "1-" + total), total, total, 0, List.of(), skipped == 0 ? List.of() : List.of(reused(skipped)));
    }

    private Item item(List<ExcelDataRow> group) {
        var first = group.getFirst();
        require(!titles.containsKey(ExchangeTemplate.GROUP) || cell(first, ExchangeTemplate.GROUP) != null, "请填写分组标识");
        var number = cell(first, ExchangeTemplate.NUMBER);
        require(!titles.containsKey(ExchangeTemplate.NUMBER) || number != null, "请填写资料编码");
        var parent = cell(first, ExchangeTemplate.PARENT);
        LocalDate date = null;
        if (session.definition().masterData() == null) {
            var value = cell(first, ExchangeTemplate.DATE);
            require(value != null, "请填写业务日期");
            try {
                date = LocalDate.parse(value);
            } catch (DateTimeParseException invalid) {
                throw new BizException(ResultEnum.PARAM_ERROR, "业务日期格式应为 yyyy-MM-dd");
            }
        }
        var values = fields(first, "head");
        var entries = new LinkedHashMap<String, List<Map<String, Object>>>();
        var links = new LinkedHashMap<String, List<BillDraft.RowLink>>();
        var localKeys = new LinkedHashMap<String, String>();
        for (var row : group) {
            if (row != first) {
                for (var column : columns) {
                    if (column.entity() == null || "head".equals(column.entity())) {
                        String current = cell(row, column.key());
                        require(current == null || current.equals(cell(first, column.key())), "第 " + row.rowNumber() + " 行「" + column.title() + "」与首行不同");
                    }
                }
            }
            for (var entry : session.definition().entries()) {
                String rowKey = cell(row, entry.key() + ExchangeTemplate.ROW_KEY);
                String owner = cell(row, entry.key() + ExchangeTemplate.OWNER_KEY);
                if (rowKey != null || owner != null || byEntity.getOrDefault(entry.key(), List.of()).stream().anyMatch(column -> cell(row, column.key()) != null)) {
                    require(rowKey != null || !titles.containsKey(entry.key() + ExchangeTemplate.ROW_KEY), "请为“" + entry.name() + "”填写行标识");
                    require(owner != null || entry.parentEntryId() == null, "请为“" + entry.name() + "”填写父行标识");
                    // 同一文件中不同父表都可使用数字 1。用表身份隔离，允许子行排在其父行之前。
                    if (rowKey != null || owner != null) {
                        String client = rowKey == null ? null : localKeys.computeIfAbsent(entry.id() + ":" + rowKey, ignored -> "row" + localKeys.size());
                        String parentKey = owner == null ? null : localKeys.computeIfAbsent(entry.parentEntryId() + ":" + owner, ignored -> "row" + localKeys.size());
                        links.computeIfAbsent(entry.key(), ignored -> new ArrayList<>()).add(new BillDraft.RowLink(client, parentKey));
                    }
                    entries.computeIfAbsent(entry.key(), ignored -> new ArrayList<>()).add(fields(row, entry.key()));
                }
            }
        }
        return new Item(first.rowNumber(), number, parent, new BillDraft(orgId, date, values, entries, links));
    }

    private String cell(ExcelDataRow row, String key) {
        var title = titles.get(key);
        if (title == null) {
            return null;
        }
        var text = row.values().get(title);
        return text == null || text.isBlank() ? null : text;
    }

    private Map<String, Object> fields(ExcelDataRow row, String entity) {
        var result = new LinkedHashMap<String, Object>();
        for (var column : byEntity.getOrDefault(entity, List.of())) {
            String value = cell(row, column.key());
            try {
                var field = column.field();
                if (value != null) {
                    result.put(field.key(), ExchangeCells.input(field, value, references.get(field.id())));
                } else {
                    require(!field.required() || field.defaulted(), "请填写必填字段");
                }
            } catch (BizException failure) {
                throw new BizException(ResultEnum.PARAM_ERROR, "第 " + row.rowNumber() + " 行「" + column.title() + "」" + failure.getMsg(), failure);
            }
        }
        return result;
    }

    private void resolveReferences(List<ExcelDataRow> rows) {
        for (var column : columns) {
            var field = column.field();
            if (field == null || field.target() == null) {
                continue;
            }
            var numbers = new LinkedHashSet<String>();
            for (var row : rows) {
                var text = cell(row, column.key());
                if (text != null) {
                    try {
                        numbers.addAll(ExchangeCells.codes(field, text));
                    } catch (BizException invalid) {
                        throw new BizException(ResultEnum.PARAM_ERROR, "第 " + row.rowNumber() + " 行「" + column.title() + "」" + invalid.getMsg(), invalid);
                    }
                }
            }
            if (!numbers.isEmpty()) {
                references.put(field.id(), session.references(field.id(), numbers));
            }
        }
    }
}
