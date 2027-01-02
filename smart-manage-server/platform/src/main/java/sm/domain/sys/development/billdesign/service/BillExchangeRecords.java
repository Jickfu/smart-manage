package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillTableFields.columns;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 只取已授权的投影，按整批单头、各类分录和引用来源读取，避免按行加载详情。 */
@Component
@RequiredArgsConstructor
class BillExchangeRecords {
    private final JdbcTemplate jdbc;
    private final BillReferences references;
    private final BillObjectReferences objects;

    List<BillExchangeGateway.Record> load(Access access, List<Long> ids, Set<String> selected, int limit) {
        if (ids.isEmpty()) {
            return List.of();
        }
        var model = access.model();
        var records = heads(access, selected, ids);
        var parents = parents(access, records.values().stream().map(BillRecordVO::parentId).filter(java.util.Objects::nonNull).distinct().toList());
        int remaining = limit;
        for (var entity : model.entities().subList(1, model.entities().size())) {
            var fields = projection(entity, selected);
            if (fields.isEmpty()) {
                continue;
            }
            var name = table(model, entity);
            String sql = "SELECT parent_id,id" + BillTableFields.parentColumn(entity) + columns(name, fields) + " FROM " + name + " WHERE parent_id = ANY(?) ORDER BY parent_id, sort LIMIT ?";
            var rows = jdbc.query(sql, (row, index) -> Map.entry(row.getLong("parent_id"),
                    new BillRecordVO.Row(row.getLong("id"), BillTableFields.read(row, fields), Map.of(), BillTableFields.parentRowId(entity, row))), new SqlArrayValue("int8", ids.toArray()), remaining + 1);
            remaining -= rows.size();
            check(remaining >= 0, "导出分录过多，请缩小查询范围");
            for (var entry : rows) {
                records.get(entry.getKey()).entries().computeIfAbsent(entity.key(), key -> new ArrayList<>()).add(entry.getValue());
            }
        }
        var names = references.history(model, List.copyOf(records.values()), access.orgId());
        var results = new ArrayList<BillExchangeGateway.Record>();
        for (var id : ids) {
            var record = records.get(id);
            var header = new BillPage.Item(id, record.version(), record.number(), record.bizDate(), record.billStatus());
            var entries = new LinkedHashMap<String, List<BillDocument.Row>>();
            record.entries().forEach((key, rows) -> entries.put(key, rows.stream().map(row -> new BillDocument.Row(row.id(), names.data(key, row.values()), row.parentRowId())).toList()));
            var document = new BillDocument(header, names.data("head", record.values()), entries);
            results.add(new BillExchangeGateway.Record(document, record.enabled(), record.parentId() == null ? null : parents.get(record.parentId())));
        }
        return results;
    }

    private static List<BillDefinitionForm.Field> projection(BillDefinitionForm.Section entity, Set<String> selected) {
        return entity.fields().stream().filter(field -> selected.contains(field.id())).toList();
    }

    private Map<Long, BillRecordVO> heads(Access access, Set<String> selected, List<Long> ids) {
        var model = access.model();
        var head = model.entities().getFirst();
        var name = table(model, head);
        var fields = projection(head, selected);
        var params = new ArrayList<>();
        params.add(new SqlArrayValue("int8", ids.toArray()));
        // 按稳定顺序锁住单头后批量读分录，锁定时再次检查可见范围。
        String visible = objects.listQuery(model).visibleOwnerIds(head, access.orgId(), access.userId(), params);
        String system = model.hasMasterData() ? ", enabled" + parentColumn(model) : ", biz_date, bill_status";
        String sql = "SELECT id,version,number" + system + columns(name, fields) + " FROM " + name + " WHERE id = ANY(?) AND id IN (" + visible + ") ORDER BY id FOR SHARE";
        var results = new HashMap<Long, BillRecordVO>();
        jdbc.query(sql, row -> {
            var values = BillTableFields.read(row, fields);
            var record = model.hasMasterData()
                    ? BillTableFields.masterRecord(model, row, values)
                    : new BillRecordVO(row.getLong("id"), row.getInt("version"), row.getString("number"), row.getObject("biz_date", LocalDate.class),
                            row.getString("bill_status"), values, new LinkedHashMap<>());
            results.put(record.id(), record);
        }, params.toArray());
        check(results.size() == ids.size(), "导出记录已变化，请刷新后重试");
        return results;
    }

    private static String parentColumn(BillDefinitionForm model) {
        return model.masterData().tree() ? ", parent_id" : "";
    }

    private Map<Long, String> parents(Access access, List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        var model = access.model();
        var head = model.entities().getFirst();
        var params = new ArrayList<>();
        params.add(new SqlArrayValue("int8", ids.toArray()));
        String visible = objects.listQuery(model).visibleOwnerIds(head, access.orgId(), access.userId(), params);
        var results = new HashMap<Long, String>();
        jdbc.query("SELECT id,number FROM " + table(model, head) + " WHERE id = ANY(?) AND id IN (" + visible + ")", row -> {
            results.put(row.getLong(1), row.getString(2));
        }, params.toArray());
        check(results.size() == ids.size(), "部分上级资料已不可见，无法导出完整的分类层级");
        return results;
    }

    Map<String, BillExchangeGateway.Existing> existing(Access access, Set<String> numbers) {
        if (numbers.isEmpty()) {
            return Map.of();
        }
        var model = access.model();
        var head = model.entities().getFirst();
        var name = table(model, head);
        var fields = head.fields().stream().filter(field -> access.fields().writable(field.id())).toList();
        var args = new ArrayList<>();
        args.add(new SqlArrayValue("varchar", numbers.toArray()));
        String visible = objects.listQuery(model).visibleOwnerIds(head, access.orgId(), access.userId(), args);
        var results = new HashMap<String, BillExchangeGateway.Existing>();
        String sql = "SELECT id,number,enabled" + parentColumn(model) + columns(name, fields) + " FROM " + name
                + " WHERE number = ANY(?) AND id IN (" + visible + ") ORDER BY id FOR SHARE";
        jdbc.query(sql, row -> {
            var parentId = model.masterData().tree() ? row.getObject("parent_id", Long.class) : null;
            results.put(row.getString("number"), new BillExchangeGateway.Existing(row.getLong("id"), parentId, row.getBoolean("enabled"), BillTableFields.read(row, fields)));
        }, args.toArray());
        return results;
    }
}
