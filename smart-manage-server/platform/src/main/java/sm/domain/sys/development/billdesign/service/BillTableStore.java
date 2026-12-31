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

import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.bill.BillStatusPolicy;
import sm.system.bill.StandardBillStatus;
import sm.system.bill.StandardBillStatusAction;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 单据聚合存取。发布和命令沿用上层事务，运行时仅使用上层按版本取得的已发布定义。 */
@Component
final class BillTableStore {
    private static final BillStatusPolicy STATUS = BillStatusPolicy.standard();
    private static final String SCOPE = "org_id = ? AND create_user = ?";
    private static final String BY_ID = " WHERE " + SCOPE + " AND id = ?";
    private static final String BY_VERSION = BY_ID + " AND bill_status = ? AND version = ?";
    private static final String HEAD = "SELECT id, version, number, biz_date, bill_status";
    private final JdbcTemplate jdbc;
    private final BillTableSchema schema;

    BillTableStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.schema = new BillTableSchema(jdbc);
    }

    List<String> plan(BillDefinitionForm installed, BillDefinitionForm next) {
        return schema.plan(installed, next);
    }

    void install(BillDefinitionForm installed, BillDefinitionForm next) {
        requireTransaction();
        schema.install(installed, next);
    }

    PageData<BillRecordVO> listPage(BillDefinitionForm definition, long orgId, long userId, BillListForm form) {
        return listPage(definition, orgId, userId, form, null);
    }

    PageData<BillRecordVO> listPage(BillDefinitionForm definition, long orgId, long userId, BillListForm form, BillDefinitionForm group) {
        return new BillListQuery(definition).page(jdbc, orgId, userId, form, group);
    }

    BillPage query(BillDefinitionForm definition, long orgId, long userId, BillQuery query) {
        requireTransaction();
        return new BillListQuery(definition).summary(jdbc, orgId, userId, query);
    }

    BillPage.Item header(BillDefinitionForm definition, long orgId, long userId, long id) {
        requireTransaction();
        // 联查会先后经过多张单据。只读摘要无须跨语句保护分录，避免与目标保存后反写源单的锁顺序相反。
        String name = table(definition, definition.entities().getFirst());
        var records = jdbc.query(HEAD + " FROM " + name + BY_ID, BillTableFields::header, orgId, userId, id);
        if (records.isEmpty()) {
            throw notFound();
        }
        return records.getFirst();
    }

    List<BillPage.Item> headers(BillDefinitionForm definition, long orgId, long userId, Set<Long> ids) {
        requireTransaction();
        if (ids.isEmpty()) {
            return List.of();
        }
        // 与单条摘要使用相同的组织和创建人范围，不能只通过关联表中的 ID 读取单据。
        String name = table(definition, definition.entities().getFirst());
        return jdbc.query(HEAD + " FROM " + name + " WHERE " + SCOPE + " AND id = ANY(?)",
                BillTableFields::header, orgId, userId, new SqlArrayValue("int8", ids.toArray()));
    }

    BillRecordVO detail(BillDefinitionForm definition, long orgId, long userId, long id) {
        return detail(definition, orgId, userId, id, false);
    }

    BillRecordVO detail(BillDefinitionForm definition, long orgId, long userId, long id, boolean lockSource) {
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
        var records = jdbc.query(HEAD + columns(headName, head.fields()) + " FROM " + headName + BY_ID + (lockSource ? " FOR UPDATE" : " FOR SHARE"),
                (result, index) -> record(result, head.fields(), entries), orgId, userId, id);
        if (records.isEmpty()) {
            throw notFound();
        }
        for (Section entity : details(definition)) {
            String name = table(definition, entity);
            String sql = "SELECT id" + columns(name, entity.fields()) + " FROM " + name + " WHERE parent_id = ? ORDER BY sort";
            entries.put(entity.key(), jdbc.query(sql, (result, index) -> new BillRecordVO.Row(
                    result.getLong("id"), BillTableFields.read(result, entity.fields())), id));
        }
        return records.getFirst();
    }

    /** 对已有单据先锁定并校验归属、版本和状态，避免在确认编辑资格前运行任何业务插件。 */
    void requireEditable(BillDefinitionForm definition, long orgId, long userId, long id, Integer version) {
        requireTransaction();
        if (definition.hasMasterData()) {
            MasterDataMaintenance.requireState(jdbc, definition, orgId, id, version, true);
            return;
        }
        lock(table(definition, definition.entities().getFirst()), orgId, userId, id, version);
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
        String current = create ? STATUS.initialStatus() : lock(name, orgId, userId, id, form.version());
        String target = submit ? STATUS.transition(StandardBillStatusAction.SUBMIT, current) : current;
        List<Object> values = BillTableFields.parameters(head, form.values());
        if (create) {
            // 标准单据使用雪花 ID 的十进制文本作不可变编码，不允许客户端传入或覆盖。
            values.addAll(List.of(id, userId, userId, Long.toString(id), orgId, form.bizDate(), target));
            affected(jdbc.update(insert(name, head, "number, org_id, biz_date, bill_status", values.size()), values.toArray()));
        } else {
            values.addAll(List.of(form.bizDate(), target, userId, orgId, userId, id, current, form.version()));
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
        for (Section entity : details) {
            List<BillSaveForm.Row> rows = form.entries().get(entity.key());
            if (rows == null || rows.size() > 100) {
                throw invalidEntries();
            }
            var keys = new LinkedHashMap<String, Long>();
            rowIds.addAll(saveRows(table(definition, entity), entity, rows, id, userId, create, keys));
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
                values.addAll(List.of(id, userId, userId, form.number().strip(), orgId));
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
        var state = lock(name, orgId, userId, id, version, fields);
        var values = Collections.unmodifiableMap(state.values());
        validate.accept(values);
        for (Section entity : details(definition)) {
            jdbc.update("DELETE FROM " + table(definition, entity) + " WHERE parent_id = ?", id);
        }
        affected(jdbc.update("DELETE FROM " + name + BY_VERSION, orgId, userId, id, state.status(), version));
        return values;
    }

    private String lock(String name, long orgId, long userId, long id, Integer version) {
        return lock(name, orgId, userId, id, version, List.of()).status();
    }

    private State lock(String name, long orgId, long userId, long id, Integer version, List<Field> fields) {
        var state = lockHead(name, orgId, userId, id, fields);
        if (!Objects.equals(state.version(), version)) {
            throw conflict();
        }
        STATUS.requireEditable(state.status());
        return state;
    }

    private State lockHead(String name, long orgId, long userId, long id, List<Field> fields) {
        var records = jdbc.query("SELECT version, bill_status" + columns(name, fields) + " FROM " + name + BY_ID + " FOR UPDATE",
                (result, index) -> new State(result.getInt("version"), result.getString("bill_status"), BillTableFields.read(result, fields)), orgId, userId, id);
        if (records.isEmpty()) {
            throw notFound();
        }
        return records.getFirst();
    }

    int lockSubmitted(BillDefinitionForm definition, long orgId, long userId, long id) {
        requireTransaction();
        var state = lockHead(table(definition, definition.entities().getFirst()), orgId, userId, id, List.of());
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
                """ + BY_VERSION, target, userId, orgId, userId, id, submitted, version));
    }

    /** 已审核源单仍允许冲回下游贡献。锁内读取当前值，同一源单的多个累计字段只更新一次版本。 */
    void accumulate(BillDefinitionForm definition, long orgId, long userId, long id, Map<Field, BigDecimal> changes) {
        requireTransaction();
        String name = table(definition, definition.entities().getFirst());
        var state = lockHead(name, orgId, userId, id, List.copyOf(changes.keySet()));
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
        args.addAll(List.of(userId, orgId, userId, id, state.status(), state.version()));
        affected(jdbc.update("UPDATE " + name + " SET " + assignments + """
                update_user = ?, update_time = LOCALTIMESTAMP, version = version + 1
                """ + BY_VERSION, args.toArray()));
    }

    private Set<Long> saveRows(String name, Section entity, List<BillSaveForm.Row> rows, long parentId, long userId, boolean create, Map<String, Long> keys) {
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
            if (row.temporaryKey() != null) {
                keys.put(row.temporaryKey(), rowId);
            }
            if (row.id() == null) {
                values.addAll(List.of(rowId, userId, userId, parentId, sort));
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
            String sql = insert(name, entity, "parent_id, sort", inserts.getFirst().length);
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

    private static String columns(String name, List<Field> fields) {
        return fields.stream().map(field -> ", " + BillTableFields.expression(name, field) + " AS " + BillTableFields.column(field)).collect(Collectors.joining());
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
