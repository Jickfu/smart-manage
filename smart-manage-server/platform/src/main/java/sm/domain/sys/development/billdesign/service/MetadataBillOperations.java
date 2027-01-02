package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillConstantQuery;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillDraftEditor;
import sm.domain.sys.development.billdesign.contract.BillDraftReceipt;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillPreparation;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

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

    BillObjectGateway.Header header(BillRuntimeReader.Access access, long id) {
        return tables.header(access.model(), access.orgId(), access.userId(), id);
    }

    void requireCreate(BillRuntimeReader.Access access) {
        tables.requireCreate(access.model(), access.orgId(), access.userId(), false);
    }

    BillLookup lookup(BillRuntimeReader.Access access, Set<Long> ids) {
        boolean canSave = access.permissions().contains("save");
        var editable = canSave ? tables.editableIds(access.model(), access.orgId(), access.userId(), ids) : Set.<Long>of();
        var readable = access.model().entities().stream().skip(1).collect(Collectors.toMap(Section::id,
                entry -> entry.fields().stream().map(field -> field.id()).filter(access.fields()::readable).collect(Collectors.toSet())));
        return new BillLookup(access.model().name(), tables.lookupHeaders(access.model(), access.orgId(), access.userId(), ids, editable), readable);
    }

    BillDocument read(BillRuntimeReader.Access access, long id, boolean lockSource) {
        var record = BillFieldSecurity.project(access, tables.source(access.model(), access.orgId(), access.userId(), id, lockSource));
        var projected = references.business(access.model(), record, access.orgId(), lockSource);
        var header = new BillPage.Item(record.id(), record.version(), record.number(), record.bizDate(), record.billStatus());
        var entries = new LinkedHashMap<String, List<BillDocument.Row>>();
        record.entries().forEach((key, rows) -> entries.put(key, rows.stream()
                .map(row -> new BillDocument.Row(row.id(), projected.data(key, row.values()), row.parentRowId())).toList()));
        return new BillDocument(header, projected.data("head", record.values()), entries);
    }

    BillReferencePage constantPage(BillRuntimeReader.Access access, String scope, String fieldId, BillConstantQuery query) {
        access.fields().requireWrite(fieldId);
        var descriptor = BillDescriptors.published(access.model(), access.version());
        var fields = "head".equals(scope)
                ? descriptor.fields().stream()
                : descriptor.entries().stream().filter(entry -> entry.id().equals(scope)).flatMap(entry -> entry.fields().stream());
        check(fields.anyMatch(field -> field.id().equals(fieldId) && field.writable() && "BASIC".equals(field.target())), "请选择可写的基础资料字段");
        // 业务单据和人员等引用不能固定到规则中。合法的基础资料复用目标编辑页的有效范围、过滤和回显。
        var form = new BillReferenceForm();
        form.setFieldId(fieldId);
        form.setPageNum(query.pageNum());
        form.setPageSize(query.pageSize());
        form.setKeyword(query.keyword());
        form.setFilterValue(query.filterValue());
        form.setIds(query.ids());
        var page = references.options(access.model(), form, access.orgId(), access.userId());
        var records = page.getRecords().stream().map(item -> new BillReferencePage.Item(item.id(), item.number(), item.name(), item.properties())).toList();
        return new BillReferencePage(page.getTotal(), records);
    }

    BillPreparation prepareDraft(BillRuntimeReader.Access access, BillDraft draft) {
        var prepared = writer.prepareDraft(access, newCommand(access, draft, null));
        var command = prepared.command();
        if (command == null) {
            return new BillPreparation(null, Map.of(), prepared.skipped());
        }
        var projection = prepared.projection();
        var entries = new LinkedHashMap<String, List<BillDocument.Data>>();
        command.entries().forEach((key, rows) -> entries.put(key, rows.stream().map(row -> projection.data(key, BillFieldWrites.readable(access, key, row.values()))).toList()));
        return new BillPreparation(projection.data("head", BillFieldWrites.readable(access, "head", command.values())), entries, prepared.skipped());
    }

    long createDraft(BillRuntimeReader.Access access, BillDraft draft) {
        return writer.draft(access, newCommand(access, draft, null), false).id();
    }

    BillDraftReceipt createDraftWithReceipt(BillRuntimeReader.Access access, BillDraft draft, Map<String, List<String>> rowKeys) {
        check(draft.entries().keySet().containsAll(rowKeys.keySet()), "临时行标识包含未提供的分录");
        var written = writer.draft(access, newCommand(access, draft, rowKeys), true);
        var protectedFields = access.model().sourceLockedFields();
        return new BillDraftReceipt(written.id(), written.temporaryIds(), protectedFields == null ? List.of() : protectedFields);
    }

    static BillSaveForm newCommand(BillRuntimeReader.Access access, BillDraft draft, Map<String, List<String>> rowKeys) {
        var model = access.model();
        var sections = model.entities();
        var values = newRow(access, sections.getFirst(), draft.values());
        var entries = new LinkedHashMap<String, List<BillSaveForm.Row>>();
        check(draft.entries().keySet().containsAll(draft.rowLinks().keySet()), "父子行关系包含未知分录");
        // 新单和分录均由目标操作分配 ID。缺省分录按空集合参与合计和校验。
        for (var entity : sections.subList(1, sections.size())) {
            var rows = draft.entries().getOrDefault(entity.key(), List.of());
            var keys = rowKeys == null ? null : rowKeys.getOrDefault(entity.key(), List.of());
            var links = draft.rowLinks().get(entity.key());
            check(links == null || links.size() == rows.size(), "请为每条分录提供对应的父子行关系");
            check(rowKeys == null || keys != null && keys.size() == rows.size(), "请为每条分录提供临时行标识");
            var seen = new HashSet<String>();
            var commands = new ArrayList<BillSaveForm.Row>();
            for (var row : rows) {
                String key = keys == null ? null : keys.get(commands.size());
                check(keys == null || key != null && !key.isBlank() && seen.add(key), "同一分录的临时行标识不能为空或重复");
                var link = links == null ? null : links.get(commands.size());
                commands.add(new BillSaveForm.Row(null, newRow(access, entity, row), key, link == null ? null : link.clientKey(), null, link == null ? null : link.parentRowKey()));
            }
            entries.put(entity.key(), commands);
        }
        return new BillSaveForm(model.objectKey(), access.version(), draft.expectedOrgId(), null, null, draft.bizDate(), values, entries);
    }

    static Map<String, Object> newRow(BillRuntimeReader.Access access, Section entity, Map<String, Object> input) {
        BillFieldWrites.requireWritable(access.fields(), entity, input);
        var values = new LinkedHashMap<>(input);
        for (var field : entity.fields()) {
            if (!access.fields().writable(field.id())) {
                continue;
            }
            var rules = field.rules();
            // 无默认来源的缺省字段补空。带默认值的缺省字段由 BillRowRules 初始化，显式传空则保留清空意图。
            if (rules == null || rules.defaultSource() == null && rules.defaultValue() == null && rules.sumFieldId() == null) {
                values.putIfAbsent(field.key(), null);
            }
        }
        return values;
    }

    BillDraftEditor.Preview prepareAmend(BillRuntimeReader.Access access, BillDraftEditor.Change change) {
        var prepared = writer.prepareAction(access, amendCommand(access, change));
        check(prepared.command() != null && prepared.skipped().isEmpty(), "追加需要目标支持完整写前准备");
        var projection = prepared.projection();
        var command = prepared.command();
        var merged = new LinkedHashMap<Long, BillDocument.Data>();
        var added = new LinkedHashMap<String, BillDocument.Data>();
        var key = access.model().entities().stream().filter(section -> change.entryId().equals(section.id())).findFirst().orElseThrow().key();
        for (var row : command.entries().get(key)) {
            if (row.id() != null && change.quantities().containsKey(row.id())) {
                merged.put(row.id(), projection.data(key, BillFieldWrites.readable(access, key, row.values())));
            } else if (row.id() == null) {
                added.put(row.temporaryKey(), projection.data(key, BillFieldWrites.readable(access, key, row.values())));
            }
        }
        var head = projection.data("head", BillFieldWrites.readable(access, "head", command.values()));
        return new BillDraftEditor.Preview(head, merged, added);
    }

    private BillSaveForm amendCommand(BillRuntimeReader.Access access, BillDraftEditor.Change change) {
        var model = access.model();
        check(change.additions().size() == change.rowKeys().size(), "追加行缺少标识");
        tables.requireEditable(model, access.orgId(), access.userId(), change.id(), change.version(), false);
        var record = tables.detail(model, access.orgId(), access.userId(), change.id());
        var rows = new LinkedHashMap<String, List<BillSaveForm.Row>>();
        var head = new LinkedHashMap<>(record.values());
        var outstanding = new HashSet<>(change.quantities().keySet());
        boolean found = false;
        for (var section : model.entities()) {
            var hidden = section.fields().stream().filter(field -> !access.fields().writable(field.id())).map(field -> field.key()).toList();
            if ("head".equals(section.key())) {
                head.keySet().removeAll(hidden);
                continue;
            }
            boolean selected = change.entryId().equals(section.id());
            var commands = new ArrayList<BillSaveForm.Row>();
            for (var row : record.entries().getOrDefault(section.key(), List.of())) {
                var values = new LinkedHashMap<>(row.values());
                values.keySet().removeAll(hidden);
                if (selected && outstanding.remove(row.id())) {
                    var quantity = section.fields().stream().filter(field -> field.id().equals(change.quantityFieldId())).findFirst();
                    check(quantity.isPresent(), "数量字段已变化");
                    access.fields().requireWrite(change.quantityFieldId());
                    values.put(quantity.orElseThrow().key(), change.quantities().get(row.id()));
                }
                commands.add(new BillSaveForm.Row(row.id(), values, null, null, row.parentRowId(), null));
            }
            if (selected) {
                found = true;
                for (int index = 0; index < change.additions().size(); index++) {
                    commands.add(new BillSaveForm.Row(null, newRow(access, section, change.additions().get(index)), change.rowKeys().get(index)));
                }
            }
            rows.put(section.key(), commands);
        }
        check(found && outstanding.isEmpty(), "合入行不存在或已移除");
        return new BillSaveForm(model.objectKey(), access.version(), access.orgId(), record.id(), record.version(), record.bizDate(), head, rows);
    }

    BillDraftReceipt amend(BillRuntimeReader.Access access, BillDraftEditor.Change change) {
        var model = access.model();
        var form = amendCommand(access, change);
        // 本命令没有附件增删语义，沿用原绑定。普通保存完整执行权限、数据版本、引用、联动与插件检查。
        var written = writer.write(access, form, false, ignored -> {
        });
        return new BillDraftReceipt(written.id(), written.temporaryIds(), model.sourceLockedFields() == null ? List.of() : model.sourceLockedFields());
    }
}
