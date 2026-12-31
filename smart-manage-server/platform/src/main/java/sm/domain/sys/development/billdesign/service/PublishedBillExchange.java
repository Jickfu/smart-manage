package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

@Component
@RequiredArgsConstructor
class PublishedBillExchange implements BillExchangeGateway {
    private final BillRuntimeReader reader;
    private final BillRuntimeWriter writer;
    private final BillTableStore tables;
    private final BillObjectReferences objects;
    private final MasterDataMaintenance masters;
    private final BillExchangeRecords records;
    private final JdbcTemplate jdbc;

    @Override
    public Session open(String objectKey, int version, long expectedOrgId, Purpose purpose) {
        BillChecks.requireContext(objectKey, version);
        BillWorkflowIdentity.requireInteractive();
        var access = reader.access(objectKey, purpose == Purpose.RECEIPT ? null : version, switch (purpose) {
            case COLUMNS -> "listPage";
            case IMPORT, RECEIPT -> "import";
            case EXPORT -> "export";
        });
        check(access.orgId() == expectedOrgId, "当前组织已切换，请重新打开数据交换");
        if (purpose == Purpose.COLUMNS && !access.permissions().contains("import") && !access.permissions().contains("export")) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "缺少导入或导出权限");
        }
        if (purpose == Purpose.IMPORT) {
            tables.requireCreate(access.model(), access.orgId(), access.userId(), false);
        }
        return new Bound(access, purpose);
    }

    private class Bound implements Session {
        private final BillRuntimeReader.Access access;
        private final BillDefinitionForm model;
        private final Purpose purpose;
        private final BillDescriptor definition;

        private Bound(BillRuntimeReader.Access access, Purpose purpose) {
            this.access = access;
            this.model = access.model();
            this.purpose = purpose;
            this.definition = BillDescriptors.exchange(model, access.version());
        }

        @Override
        public BillDescriptor definition() {
            return definition;
        }

        @Override
        public boolean automaticNumber() {
            return model.numbering() != null;
        }

        @Override
        public BillFieldAccess fields() {
            return access.fields();
        }

        private void require(Purpose requested) {
            BillChecks.requireContext(model.objectKey(), access.version());
            check(purpose == requested, "当前交换用途不支持此操作");
        }

        @Override
        public List<BillExchangeGateway.Record> export(Query query, Set<String> selected, int limit) {
            require(Purpose.EXPORT);
            selected.forEach(fields()::requireRead);
            var form = new BillListForm();
            form.setKeyword(query.keyword());
            form.setFilters(query.filters());
            form.setSortField(query.sortField());
            form.setSortOrder(query.sortOrder());
            form.setTreeNodeId(query.treeNodeId());
            form.setIncludeNode(query.includeNode());
            form.setIncludeChildren(query.includeChildren());
            boolean grouped = query.treeNodeId() != null && model.hasMasterData() && model.masterData().grouped();
            if (grouped) {
                fields().requireRead(model.masterData().groupFieldId());
            }
            var group = grouped ? masters.groupModel(model) : null;
            var lookup = objects.listQuery(BillListFields.readable(model, fields()));
            var ids = lookup.exportIds(jdbc, access.orgId(), access.userId(), form, group, query.ids(), limit);
            return records.load(access, ids, selected, limit);
        }

        @Override
        public Map<String, String> references(String fieldId, Set<String> numbers) {
            require(Purpose.IMPORT);
            fields().requireWrite(fieldId);
            var field = model.entities().stream().flatMap(section -> section.fields().stream()).filter(item -> item.id().equals(fieldId))
                    .findFirst().orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "引用字段不存在"));
            var source = BillReferenceSource.of(field);
            var values = new HashMap<String, String>();
            if (source.objectRef() != null) {
                return objects.numberIds(source.objectRef(), numbers);
            } else if (!numbers.isEmpty()) {
                var params = new HashMap<>(source.params(access.orgId()));
                params.put("numbers", numbers);
                new NamedParameterJdbcTemplate(jdbc).query("SELECT candidate.number,candidate.id" + source.query(true) + " WHERE candidate.number IN (:numbers)",
                        params, row -> {
                            check(values.put(row.getString(1), row.getString(2)) == null, "存在多个相同编码的引用，请核对：" + field.name());
                        });
            }
            return values;
        }

        @Override
        public Map<String, Existing> existing(Set<String> numbers) {
            require(Purpose.IMPORT);
            check(model.hasMasterData(), "仅基础资料可按编码核对");
            if (model.masterData().tree()) {
                // 与维护和启停一致，先锁定组织内的层级，再锁父节点和需要复核的资料行。
                MasterDataHierarchy.lock(jdbc, model, access.orgId());
            }
            return records.existing(access, numbers);
        }

        @Override
        public Preview preview(Input input) {
            var prepared = writer.prepareSave(access, command(input));
            var values = new HashMap<String, Object>();
            if (prepared.command() != null && model.hasMasterData()) {
                for (var field : definition.fields()) {
                    if (field.writable() && fields().writable(field.id())) {
                        values.put(field.key(), prepared.command().values().get(field.key()));
                    }
                }
            }
            return new Preview(values, prepared.skipped());
        }

        @Override
        public long create(Input input) {
            var form = command(input);
            if (model.hasMasterData()) {
                masters.beforeSave(access, form);
            }
            return writer.draft(access, form, false).id();
        }

        private BillSaveForm command(Input input) {
            require(Purpose.IMPORT);
            var allowed = new java.util.HashSet<String>();
            for (var field : definition.fields()) {
                if (field.writable() && fields().writable(field.id())) {
                    allowed.add(field.key());
                }
            }
            check(allowed.containsAll(input.data().values().keySet()), "导入包含不可写的单头字段");
            var entries = new java.util.HashSet<String>();
            for (var section : definition.entries()) {
                entries.add(section.key());
                allowed.clear();
                for (var field : section.fields()) {
                    if (field.writable() && fields().writable(field.id())) {
                        allowed.add(field.key());
                    }
                }
                for (var row : input.data().entries().getOrDefault(section.key(), List.of())) {
                    check(allowed.containsAll(row.keySet()), "导入包含不可写的明细字段");
                }
            }
            check(entries.containsAll(input.data().entries().keySet()), "导入包含未发布的明细");
            var command = MetadataBillOperations.newCommand(access, input.data(), null);
            return new BillSaveForm(command.objectKey(), command.publishedVersion(), command.expectedOrgId(), null, null, command.bizDate(), command.values(), command.entries(), null, input.number(), input.parentId());
        }
    }
}
