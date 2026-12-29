package sm.domain.sys.development.billdesign.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;

/** 在调用方已授权、持有发布版本锁的事务里，按业务键操作设计器发布的单据。 */
@Component
@RequiredArgsConstructor
class MetadataBillOperations {
    private final BillTableStore tables;
    private final BillReferences references;
    private final BillRuntimeWriter writer;

    BillPage query(BillRuntimeReader.Access access, BillQuery query) {
        return tables.query(access.model(), access.orgId(), access.userId(), query);
    }

    BillDocument read(BillRuntimeReader.Access access, long id) {
        var record = tables.detail(access.model(), access.orgId(), access.userId(), id);
        var history = references.history(access.model(), List.of(record), access.orgId());
        var header = new BillPage.Item(record.id(), record.version(), record.number(), record.bizDate(), record.billStatus());
        var entries = new LinkedHashMap<String, List<BillDocument.Row>>();
        record.entries().forEach((key, rows) -> entries.put(key, rows.stream()
                .map(row -> new BillDocument.Row(row.id(), history.data(key, row.values()))).toList()));
        return new BillDocument(header, history.data("head", record.values()), entries);
    }

    long createDraft(BillRuntimeReader.Access access, BillDraft draft) {
        var model = access.model();
        var sections = model.entities();
        var values = newRow(sections.getFirst(), draft.values());
        var entries = new LinkedHashMap<String, List<BillSaveForm.Row>>();
        // 新单和分录均由目标操作分配 ID。缺省分录按空集合参与合计和校验。
        for (var entity : sections.subList(1, sections.size())) {
            var rows = draft.entries().getOrDefault(entity.key(), List.of());
            entries.put(entity.key(), rows.stream().map(row -> new BillSaveForm.Row(null, newRow(entity, row))).toList());
        }
        var command = new BillSaveForm(model.objectKey(), access.version(), draft.expectedOrgId(), null, null, draft.bizDate(), values, entries);
        return writer.write(access, command, false);
    }

    private static Map<String, Object> newRow(Section entity, Map<String, Object> input) {
        var values = new LinkedHashMap<>(input);
        for (var field : entity.fields()) {
            var rules = field.rules();
            // 无默认来源的缺省字段补空。带默认值的缺省字段由 BillRowRules 初始化，显式传空则保留清空意图。
            if (rules == null || rules.defaultSource() == null && rules.defaultValue() == null && rules.sumFieldId() == null) {
                values.putIfAbsent(field.key(), null);
            }
        }
        return values;
    }
}
