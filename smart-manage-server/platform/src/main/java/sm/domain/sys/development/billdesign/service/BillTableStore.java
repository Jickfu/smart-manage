package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRowScope.Purpose;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatus;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillTableFields.columns;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 单据聚合存取。发布和命令沿用上层事务，运行时仅使用上层按版本取得的已发布定义。 */
@Component
final class BillTableStore {
    private static final BillStatusPolicy STATUS = BillStatusPolicy.standard();
    // 整单写入先用授权条件锁定单头。在同一事务内复核不可变的组织、状态和行版本。
    private static final String BY_VERSION = " WHERE org_id = ? AND id = ? AND bill_status = ? AND version = ?";
    private static final String HEAD = "SELECT id, version, number, biz_date, bill_status";
    private final JdbcTemplate jdbc;
    private final BillTableSchema schema;

    private final UserDataScopeReader scopes;
    private final BillNumbers numbers;
    private final BillObjectReferences objects;

    BillTableStore(JdbcTemplate jdbc, UserDataScopeReader scopes, BillNumbers numbers, BillObjectReferences objects) {
        this.jdbc = jdbc;
        this.scopes = scopes;
        this.numbers = numbers;
        this.objects = objects;
        this.schema = new BillTableSchema(jdbc);
    }

    List<String> plan(BillDefinitionForm installed, BillDefinitionForm next) {
        return plan(installed, next, List.of());
    }

    List<String> plan(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        var changes = new ArrayList<>(schema.plan(installed, next, guards));
        BillDataPolicies.checkExisting(jdbc, installed, next);
        if (!Objects.equals(installed == null ? null : installed.dataPolicy(), next.dataPolicy())) {
            var actions = next.dataPolicy() == null ? List.<String>of() : next.dataPolicy().actions();
            changes.add(actions.isEmpty() ? "恢复当前组织与创建人范围" : "调整按角色控制的数据范围，请核对已有角色授权：" + String.join("、", actions));
        }
        return List.copyOf(changes);
    }

    void install(BillDefinitionForm installed, BillDefinitionForm next) {
        install(installed, next, List.of());
    }

    void install(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        requireTransaction();
        BillDataPolicies.checkExisting(jdbc, installed, next);
        schema.install(installed, next, guards);
    }

    PageData<BillRecordVO> listPage(BillDefinitionForm definition, long orgId, long userId, BillListForm form) {
        return listPage(definition, orgId, userId, form, null);
    }

    PageData<BillRecordVO> listPage(BillDefinitionForm definition, long orgId, long userId, BillListForm form, BillDefinitionForm group) {
        return new BillListQuery(definition, scopes, new BillListProperties(objects)).page(jdbc, orgId, userId, form, group);
    }

    BillPage query(BillDefinitionForm definition, long orgId, long userId, BillQuery query) {
        requireTransaction();
        return new BillListQuery(definition, scopes, new BillListProperties(objects)).summary(jdbc, orgId, userId, query);
    }

    BillObjectGateway.Header header(BillDefinitionForm definition, long orgId, long userId, long id) {
        requireTransaction();
        // 联查会先后经过多张单据。只读摘要无须跨语句保护分录，避免与目标保存后反写源单的锁顺序相反。
        String name = table(definition, definition.entities().getFirst());
        var scope = BillRowScope.resolve(definition, orgId, userId, scopes, Purpose.READ);
        var records = jdbc.query(HEAD + ", org_id FROM " + name + scope.byId(),
                (result, index) -> new BillObjectGateway.Header(BillTableFields.header(result, index), result.getLong("org_id")), scope.arguments(id));
        if (records.isEmpty()) {
            throw notFound();
        }
        return records.getFirst();
    }

    Map<Long, BillLookup.Item> lookupHeaders(BillDefinitionForm definition, long orgId, long userId, Set<Long> ids, Set<Long> editable) {
        requireTransaction();
        if (ids.isEmpty()) {
            return Map.of();
        }
        String name = table(definition, definition.entities().getFirst());
        var scope = BillRowScope.resolve(definition, orgId, userId, scopes, Purpose.READ);
        var result = new LinkedHashMap<Long, BillLookup.Item>();
        // 同一条查询读取状态与实际在审轮次，启用审批之前的已提交单据仍按当时的生效条件统计。
        var sql = "SELECT id, number, bill_status, EXISTS (SELECT 1 FROM t_sys_bill_approval approval WHERE approval.object_key=? AND approval.bill_id=" + name + ".id AND approval.outcome IS NULL) AS awaiting FROM " + name + " WHERE " + scope.condition() + " AND id=ANY(?)";
        var args = new ArrayList<Object>();
        args.add(definition.objectKey());
        Collections.addAll(args, scope.arguments(new SqlArrayValue("int8", ids.toArray())));
        jdbc.query(sql, row -> {
            long id = row.getLong("id");
            String status = row.getString("bill_status");
            result.put(id, new BillLookup.Item(row.getString("number"),
                    editable.contains(id) && StandardBillStatus.SAVED.getValue().equals(status), status, row.getBoolean("awaiting")));
        }, args.toArray());
        return result;
    }

    List<BillRecordVO> withRowActions(BillRuntimeReader.Access access, List<BillRecordVO> records) {
        return BillRowActions.attach(jdbc, scopes, access, records);
    }

    /** 联查的编辑标记需要按已授权的实际行计算，不从列表菜单推断。 */
    Set<Long> editableIds(BillDefinitionForm definition, long orgId, long userId, Set<Long> ids) {
        requireTransaction();
        if (ids.isEmpty() || definition.dataPolicy() == null) {
            return ids;
        }
        var scope = BillRowScope.resolve(definition, orgId, userId, scopes, Purpose.SAVE);
        return Set.copyOf(jdbc.queryForList("SELECT id FROM " + table(definition, definition.entities().getFirst())
                + " WHERE " + scope.condition() + " AND id = ANY(?)", Long.class, scope.arguments(new SqlArrayValue("int8", ids.toArray()))));
    }

    BillRecordVO detail(BillDefinitionForm definition, long orgId, long userId, long id) {
        return detail(definition, orgId, userId, id, false, Purpose.READ);
    }

    BillRecordVO source(BillDefinitionForm definition, long orgId, long userId, long id, boolean lockSource) {
        return detail(definition, orgId, userId, id, lockSource, Purpose.SOURCE);
    }

    private BillRecordVO detail(BillDefinitionForm definition, long orgId, long userId, long id, boolean lockSource, Purpose purpose) {
        requireTransaction();
        Section head = definition.entities().getFirst();
        // 所有分录写入都先锁单头。正式下推直接取得排他锁，避免两笔反写同时持有共享锁再锁升级。
        var entries = new LinkedHashMap<String, List<BillRecordVO.Row>>();
        String headName = table(definition, head);
        if (definition.hasMasterData()) {
            var sql = "SELECT id, version, number, enabled" + (definition.masterData().tree() ? ", parent_id" : "")
                    + columns(headName, head.fields()) + " FROM " + headName + " WHERE org_id = ? AND id = ? FOR SHARE";
            var records = jdbc.query(sql, (result, index) -> BillTableFields.masterRecord(definition, result, BillTableFields.read(result, head.fields())), orgId, id);
            if (records.isEmpty()) {
                throw new BizException(ResultEnum.NOT_FOUND, "基础资料不存在或无权访问");
            }
            return records.getFirst();
        }
        var scope = BillRowScope.resolve(definition, orgId, userId, scopes, purpose);
        var records = jdbc.query(HEAD + columns(headName, head.fields()) + " FROM " + headName + scope.byId() + (lockSource ? " FOR UPDATE" : " FOR SHARE"),
                (result, index) -> record(result, head.fields(), entries), scope.arguments(id));
        if (records.isEmpty()) {
            throw notFound();
        }
        for (Section entity : details(definition)) {
            String name = table(definition, entity);
            String sql = "SELECT id" + BillTableFields.parentColumn(entity) + columns(name, entity.fields()) + " FROM " + name + " WHERE parent_id = ? ORDER BY sort";
            entries.put(entity.key(), jdbc.query(sql, (result, index) -> new BillRecordVO.Row(
                    result.getLong("id"), BillTableFields.read(result, entity.fields()), Map.of(), BillTableFields.parentRowId(entity, result)), id));
        }
        return records.getFirst();
    }

    /** 存量核验在单头上同时应用读取、保存和当前组织范围。只有已锁定的授权单头才能加载分录。 */
    List<BillRecordVO> backfillBatch(BillDefinitionForm definition, long orgId, long userId, List<Long> ids) {
        requireTransaction();
        var scope = BillRowScope.resolve(definition, orgId, userId, scopes, Purpose.SAVE);
        var head = definition.entities().getFirst();
        String name = table(definition, head);
        String sql = HEAD + columns(name, head.fields()) + " FROM " + name + " WHERE " + scope.condition() + " AND id=ANY(?) ORDER BY id FOR SHARE";
        var records = jdbc.query(sql, (result, index) -> record(result, head.fields(), new LinkedHashMap<>()), scope.arguments(new SqlArrayValue("int8", ids.toArray())));
        if (records.isEmpty()) {
            return records;
        }
        var owners = records.stream().collect(Collectors.toMap(BillRecordVO::id, BillRecordVO::entries));
        for (var section : details(definition)) {
            String source = table(definition, section);
            owners.values().forEach(entries -> entries.put(section.key(), new ArrayList<>()));
            String rows = "SELECT parent_id,id" + BillTableFields.parentColumn(section) + columns(source, section.fields()) + " FROM " + source + " WHERE parent_id=ANY(?) ORDER BY parent_id,sort";
            jdbc.query(rows, result -> {
                var entry = new BillRecordVO.Row(result.getLong("id"), BillTableFields.read(result, section.fields()), Map.of(), BillTableFields.parentRowId(section, result));
                owners.get(result.getLong("parent_id")).get(section.key()).add(entry);
            }, new SqlArrayValue("int8", owners.keySet().toArray()));
        }
        return records;
    }

    /** 对已有单据先锁定并校验归属、版本和状态，避免在确认编辑资格前运行任何业务插件。 */
    void requireEditable(BillDefinitionForm definition, long orgId, long userId, long id, Integer version, boolean submit) {
        requireTransaction();
        if (definition.hasMasterData()) {
            MasterDataMaintenance.requireState(jdbc, definition, orgId, id, version, true);
            return;
        }
        lock(definition, orgId, userId, id, version, Purpose.write(submit), List.of());
    }

    void requireCreate(BillDefinitionForm definition, long orgId, long userId, boolean submit) {
        if (!definition.hasMasterData() && !BillRowScope.resolve(definition, orgId, userId, scopes, Purpose.write(submit)).canCreate()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "当前数据范围不允许在本组织新增该单据");
        }
    }

    /** 对已有单据预检写入范围。回执重放和反写不限定暂存状态，真正写入时仍在锁内复核。 */
    void requireWriteAccess(BillDefinitionForm model, long orgId, long userId, long id, boolean submit) {
        requireTransaction();
        if (model.hasMasterData()) {
            detail(model, orgId, userId, id);
            return;
        }
        checkAccess(model, orgId, userId, id, Purpose.write(submit), false);
    }

    void requireAttachmentAccess(BillDefinitionForm model, long orgId, long userId, long id, boolean edit) {
        if (edit) {
            requireTransaction();
        }
        checkAccess(model, orgId, userId, id, edit ? Purpose.SAVE : Purpose.READ, edit);
    }

    private void checkAccess(BillDefinitionForm model, long orgId, long userId, long id, Purpose purpose, boolean edit) {
        var scope = BillRowScope.resolve(model, orgId, userId, scopes, purpose);
        var sql = "SELECT bill_status FROM " + table(model, model.entities().getFirst()) + scope.byId() + (edit ? " FOR UPDATE" : "");
        var states = jdbc.queryForList(sql, String.class, scope.arguments(id));
        if (states.isEmpty()) {
            throw notFound();
        }
        if (edit) {
            STATUS.requireEditable(states.getFirst());
        }
    }

    long save(BillDefinitionForm definition, long orgId, long userId, BillSaveForm form, boolean submit) {
        return saveWithIds(definition, orgId, userId, form, submit).id();
    }

    record Written(long id, Set<Long> rowIds, Map<String, Map<String, Long>> temporaryIds) {
    }

    Written saveWithIds(BillDefinitionForm definition, long orgId, long userId, BillSaveForm form, boolean submit) {
        requireTransaction();
        Section head = definition.entities().getFirst();
        String name = table(definition, head);
        boolean create = form.id() == null;
        long id = create ? IdWorker.getId() : form.id();
        if (definition.hasMasterData()) {
            BillChecks.check(!submit, "基础资料不能提交");
            saveMasterData(definition, head, name, id, orgId, userId, form);
            saveReferences(name, head, Map.of(id, form.values()), create);
            return new Written(id, Set.of(), Map.of());
        }
        String current = create ? STATUS.initialStatus() : lock(definition, orgId, userId, id, form.version(), Purpose.write(submit), List.of()).status();
        String target = submit ? STATUS.transition(StandardBillStatusAction.SUBMIT, current) : current;
        List<Object> values = BillTableFields.parameters(head, form.values());
        if (create) {
            String number = definition.numbering() == null ? Long.toString(id) : numbers.next(definition, orgId, form.bizDate());
            values.addAll(List.of(id, userId, userId, number, orgId, form.bizDate(), target));
            affected(jdbc.update(insert(name, head, "number, org_id, biz_date, bill_status", values.size()), values.toArray()));
        } else {
            values.addAll(List.of(form.bizDate(), target, userId, orgId, id, current, form.version()));
            affected(jdbc.update("UPDATE " + name + " SET " + assignments(head) + """
                    biz_date = ?, bill_status = ?, update_user = ?, update_time = LOCALTIMESTAMP, version = version + 1
                    """ + BY_VERSION, values.toArray()));
        }
        saveReferences(name, head, Map.of(id, form.values()), create);
        List<Section> details = details(definition);
        if (form.entries() == null || form.entries().size() != details.size()) {
            throw invalidEntries();
        }
        var rowIds = new HashSet<Long>();
        var temporaryIds = new LinkedHashMap<String, Map<String, Long>>();
        var clientIds = new LinkedHashMap<String, Long>();
        for (Section entity : details) {
            List<BillSaveForm.Row> rows = form.entries().get(entity.key());
            if (rows == null || rows.size() > 100) {
                throw invalidEntries();
            }
            var keys = new LinkedHashMap<String, Long>();
            rowIds.addAll(saveRows(table(definition, entity), entity, rows, id, userId, create, keys, clientIds));
            if (!keys.isEmpty()) {
                temporaryIds.put(entity.key(), keys);
            }
        }
        return new Written(id, rowIds, temporaryIds);
    }

    private void saveMasterData(BillDefinitionForm model, Section head, String name, long id, long orgId, long userId, BillSaveForm form) {
        List<Object> values = BillTableFields.parameters(head, form.values());
        boolean tree = model.masterData().tree();
        try {
            if (form.id() == null) {
                String number = model.numbering() == null ? form.number().strip() : numbers.next(model, orgId, LocalDate.now());
                values.addAll(List.of(id, userId, userId, number, orgId));
                if (tree) {
                    values.add(form.parentId());
                }
                affected(jdbc.update(insert(name, head, tree ? "number, org_id, parent_id" : "number, org_id", values.size()), values.toArray()));
            } else {
                if (tree) {
                    values.add(form.parentId());
                }
                values.addAll(List.of(userId, orgId, id, form.version()));
                affected(jdbc.update("UPDATE " + name + " SET " + assignments(head) + (tree ? "parent_id = ?, " : "")
                        + "update_user = ?, update_time = LOCALTIMESTAMP, version = version + 1 WHERE org_id = ? AND id = ? AND version = ? AND enabled", values.toArray()));
            }
        } catch (DuplicateKeyException conflict) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "基础资料编码已存在", conflict);
        }
    }

    /** 在同一行锁下读出已持久化的单头。删除插件不能信任页面返回的业务字段。 */
    Map<String, Object> delete(BillDefinitionForm definition, long orgId, long userId, long id, int version, Consumer<Map<String, Object>> validate) {
        requireTransaction();
        var head = definition.entities().getFirst();
        String name = table(definition, head);
        var fields = definition.plugins().stream().anyMatch(item -> item.enabled() && item.event().startsWith("delete.")) ? head.fields() : List.<Field>of();
        var state = lock(definition, orgId, userId, id, version, Purpose.DELETE, fields);
        var values = Collections.unmodifiableMap(state.values());
        validate.accept(values);
        for (Section entity : details(definition)) {
            jdbc.update("DELETE FROM " + table(definition, entity) + " WHERE parent_id = ?", id);
        }
        affected(jdbc.update("DELETE FROM " + name + BY_VERSION, orgId, id, state.status(), version));
        return values;
    }

    private State lock(BillDefinitionForm model, long orgId, long userId, long id, Integer version, Purpose purpose, List<Field> fields) {
        var scope = BillRowScope.resolve(model, orgId, userId, scopes, purpose);
        var state = lockHead(table(model, model.entities().getFirst()), scope, id, fields);
        if (!Objects.equals(state.version(), version)) {
            throw conflict();
        }
        STATUS.requireEditable(state.status());
        return state;
    }

    private State lockHead(String name, BillRowScope scope, long id, List<Field> fields) {
        var records = jdbc.query("SELECT version, bill_status" + columns(name, fields) + " FROM " + name + scope.byId() + " FOR UPDATE",
                (result, index) -> new State(result.getInt("version"), result.getString("bill_status"), BillTableFields.read(result, fields)), scope.arguments(id));
        if (records.isEmpty()) {
            throw notFound();
        }
        return records.getFirst();
    }

    int lockSubmitted(BillDefinitionForm definition, long orgId, long userId, long id) {
        requireTransaction();
        // 轮次授权由 BillApprovalStore 在锁前、锁后核对。协作提交人可能不是创建人，审批结果不能因其离职被阻塞。
        var bound = definition.dataPolicy() == null
                ? new BillRowScope("org_id = ? AND create_user = ?", List.of(orgId, userId), false)
                : new BillRowScope("org_id = ?", List.of(orgId), false);
        var state = lockHead(table(definition, definition.entities().getFirst()), bound, id, List.of());
        BillChecks.current(StandardBillStatus.SUBMITTED.getValue().equals(state.status()));
        return state.version();
    }

    void complete(BillDefinitionForm definition, long orgId, long userId, long id, int version, boolean approved) {
        requireTransaction();
        String name = table(definition, definition.entities().getFirst());
        String submitted = StandardBillStatus.SUBMITTED.getValue();
        String target = approved ? STATUS.transition(StandardBillStatusAction.AUDIT, submitted) : STATUS.initialStatus();
        affected(jdbc.update("UPDATE " + name + """
                 SET bill_status = ?, update_user = ?, update_time = LOCALTIMESTAMP, version = version + 1
                """ + BY_VERSION, target, userId, orgId, id, submitted, version));
    }

    /** 已审核源单仍允许冲回下游贡献。锁内读取当前值，同一源单的多个累计字段只更新一次版本。 */
    void accumulate(BillDefinitionForm definition, long orgId, long userId, long id, Map<Field, BigDecimal> changes) {
        requireTransaction();
        String name = table(definition, definition.entities().getFirst());
        var state = lockHead(name, BillRowScope.resolve(definition, orgId, userId, scopes, Purpose.SAVE), id, List.copyOf(changes.keySet()));
        if (!StandardBillStatus.SAVED.getValue().equals(state.status()) && !StandardBillStatus.SUBMITTED.getValue().equals(state.status())
                && !(definition.workflowEnabled() && StandardBillStatus.AUDITED.getValue().equals(state.status()))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "当前源单状态不允许反写");
        }
        if (changes.isEmpty()) {
            return;
        }
        var assignments = new StringBuilder();
        List<Object> args = new ArrayList<>();
        changes.forEach((field, delta) -> {
            var total = BillAccumulators.add(field, state.values().get(field.key()), delta);
            assignments.append(BillTableFields.column(field)).append(" = ?, ");
            args.add("INTEGER".equals(field.type()) ? total.longValueExact() : total);
        });
        args.addAll(List.of(userId, orgId, id, state.status(), state.version()));
        affected(jdbc.update("UPDATE " + name + " SET " + assignments + """
                update_user = ?, update_time = LOCALTIMESTAMP, version = version + 1
                """ + BY_VERSION, args.toArray()));
    }

    private Set<Long> saveRows(String name, Section entity, List<BillSaveForm.Row> rows, long parentId, long userId, boolean create, Map<String, Long> keys, Map<String, Long> clientIds) {
        // ID 必须来自当前分录表、当前父单且仅使用一次。完整集合中未再使用的旧 ID 才允许删除。
        var removed = new HashSet<Long>();
        if (!create) {
            removed.addAll(jdbc.queryForList("SELECT id FROM " + name + " WHERE parent_id = ? FOR UPDATE", Long.class, parentId));
        }
        for (BillSaveForm.Row row : rows) {
            if (row.id() != null && !removed.remove(row.id())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "明细行重复或不属于当前单据");
            }
        }
        if (!removed.isEmpty()) {
            var parameters = new ArrayList<>(removed);
            parameters.add(parentId);
            affected(jdbc.update("DELETE FROM " + name + " WHERE id IN (" + placeholders(removed.size()) + ") AND parent_id = ?", parameters.toArray()), removed.size());
        }
        List<Object[]> inserts = new ArrayList<>();
        List<Object[]> updates = new ArrayList<>();
        Map<Long, Map<String, Object>> references = new LinkedHashMap<>();
        int sort = 0;
        for (BillSaveForm.Row row : rows) {
            sort++;
            List<Object> values = BillTableFields.parameters(entity, row.values());
            long rowId = row.id() == null ? IdWorker.getId() : row.id();
            references.put(rowId, row.values());
            // 在构造 INSERT 的同一行建立回执，重复内容和后续排序都不改变行身份。
            if (row.clientKey() != null) {
                clientIds.put(row.clientKey(), rowId);
                if (row.temporaryKey() == null) {
                    keys.put(row.clientKey(), rowId);
                }
            }
            if (row.temporaryKey() != null) {
                keys.put(row.temporaryKey(), rowId);
            }
            if (row.id() == null) {
                values.addAll(List.of(rowId, userId, userId, parentId, sort));
                if (entity.parentEntryId() != null) {
                    var owner = row.parentRowKey() == null ? row.parentRowId() : clientIds.get(row.parentRowKey());
                    BillChecks.check(owner != null, "未取得父分录写入回执");
                    values.add(owner);
                }
                inserts.add(values.toArray());
            } else {
                values.addAll(List.of(sort, userId, parentId, row.id()));
                updates.add(values.toArray());
            }
        }
        if (!updates.isEmpty()) {
            // sort 从 1 开始，先移到负区间，交换行序时不会与尚未移动的行触发唯一冲突。
            affected(jdbc.update("UPDATE " + name + " SET sort = -sort WHERE parent_id = ?", parentId), updates.size());
            String sql = "UPDATE " + name + " SET " + assignments(entity)
                    + "sort = ?, update_user = ?, update_time = LOCALTIMESTAMP WHERE parent_id = ? AND id = ?";
            for (int count : jdbc.batchUpdate(sql, updates)) {
                affected(count);
            }
        }
        if (!inserts.isEmpty()) {
            String sql = insert(name, entity, entity.parentEntryId() == null ? "parent_id, sort" : "parent_id, sort, parent_row_id", inserts.getFirst().length);
            for (int count : jdbc.batchUpdate(sql, inserts)) {
                // 驱动重写批量 INSERT 时成功的语句可能没有逐行计数。
                if (count != Statement.SUCCESS_NO_INFO) {
                    affected(count);
                }
            }
        }
        saveReferences(name, entity, references, create);
        return references.keySet();
    }

    /** 所属单头已锁定，分录 ID 已核对归属。保留每个目标的选择顺序，删除所属行由外键同步清理。 */
    private void saveReferences(String name, Section entity, Map<Long, Map<String, Object>> rows, boolean create) {
        if (rows.isEmpty() || !BillTableFields.relations(entity)) {
            return;
        }
        String relation = BillTableFields.relationTable(name);
        if (!create) {
            jdbc.update("DELETE FROM " + relation + " WHERE owner_id IN (" + placeholders(rows.size()) + ")", rows.keySet().toArray());
        }
        List<Object[]> inserts = new ArrayList<>();
        for (var field : entity.fields()) {
            if (BillTableFields.relation(field)) {
                rows.forEach((owner, values) -> {
                    if (values.get(field.key()) instanceof List<?> ids) {
                        int sort = 0;
                        for (var id : ids) {
                            inserts.add(new Object[]{owner, field.id(), Long.valueOf((String) id), ++sort});
                        }
                    }
                });
            }
        }
        if (!inserts.isEmpty()) {
            for (int count : jdbc.batchUpdate("INSERT INTO " + relation + " (owner_id, field_id, target_id, sort) VALUES (?, ?, ?, ?)", inserts)) {
                if (count != Statement.SUCCESS_NO_INFO) {
                    affected(count);
                }
            }
        }
    }

    private static String insert(String name, Section entity, String header, int count) {
        String fields = entity.fields().stream().filter(field -> !BillTableFields.relation(field)).map(field -> BillTableFields.column(field) + ", ").collect(Collectors.joining());
        return "INSERT INTO " + name + " (" + fields + "id, create_user, update_user, " + header
                + ", create_time, update_time) VALUES (" + placeholders(count) + ", LOCALTIMESTAMP, LOCALTIMESTAMP)";
    }

    private static String placeholders(int count) {
        return String.join(", ", Collections.nCopies(count, "?"));
    }

    private static String assignments(Section entity) {
        return entity.fields().stream().filter(field -> !BillTableFields.relation(field)).map(field -> BillTableFields.column(field) + " = ?, ").collect(Collectors.joining());
    }

    private static BillRecordVO record(ResultSet result, List<Field> fields, Map<String, List<BillRecordVO.Row>> entries) throws SQLException {
        return new BillRecordVO(result.getLong("id"), result.getInt("version"), result.getString("number"),
                result.getObject("biz_date", LocalDate.class), result.getString("bill_status"), BillTableFields.read(result, fields), entries);
    }

    private static List<Section> details(BillDefinitionForm definition) {
        return definition.entities().subList(1, definition.entities().size());
    }

    private static void affected(int count) {
        affected(count, 1);
    }

    private static void affected(int count, int expected) {
        if (count != expected) {
            throw conflict();
        }
    }

    private static BizException conflict() {
        return new BizException(ResultEnum.DATA_CONFLICT, "单据已发生变化，请刷新后重试");
    }

    private static BizException notFound() {
        return new BizException(ResultEnum.NOT_FOUND, "单据不存在或无权访问");
    }

    private static BizException invalidEntries() {
        return new BizException(ResultEnum.PARAM_ERROR, "请完整提交各分录，每个分录最多 100 行");
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("单据聚合存取要求已有事务");
        }
    }

    private record State(int version, String status, Map<String, Object> values) {
    }
}
