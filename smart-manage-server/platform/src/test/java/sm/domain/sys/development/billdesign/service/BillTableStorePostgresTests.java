package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.postgresql.PGConnection;
import org.springframework.jdbc.core.ConnectionCallback;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 真实 PostgreSQL 验证安装、升级与业务读写的事务边界。所有表只在本次独占测试库中存在。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillTableStorePostgresTests {
    private static final long ORG = 41;
    private static final long USER = 81;
    private static final LocalDate DATE = LocalDate.of(2026, 10, 3);
    private static final String COMMENT = "说明 '中文' \\ 与问号 ? ;";
    private final String headTable = "t_verify_sample_" + UUID.randomUUID().toString().substring(0, 8);
    private final String entryTable = headTable + "_cost";
    private final PostgresWriteFixture database = new PostgresWriteFixture();
    private final BillTableStore store = new BillTableStore(database.jdbc, null, null, null);
    private final BillDefinitionForm initial = definition(50, null);

    @BeforeEach
    void requireVerificationDatabase() {
        assertTrue(database.jdbc.queryForObject("SELECT current_database()", String.class).startsWith("smart_manage_verify_"));
    }

    @Test
    void installChildTableAndRetainOwnershipWhenBothListsChangeOrder() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var field = new Field("allocated", "amount", "分配", "DECIMAL", "amount", true, null, 16, 2, null, null, null, null, null);
            var child = new Section("plans", "plans", "计划", headTable + "_plan", List.of(field), "entries", "money", "allocated");
            var sections = new ArrayList<>(initial.entities());
            sections.add(child);
            var model = new BillDefinitionForm(initial.objectKey(), initial.name(), sections, null, initial.listFields(), initial.operations(), List.of(), null);
            store.install(null, initial);
            store.install(initial, model);
            assertTrue(store.plan(model, model).isEmpty());
            var first = new BillSaveForm.Row(null, Map.of("amount", "2"), null, "first", null, null);
            var second = new BillSaveForm.Row(null, Map.of("amount", "2"), null, "second", null, null);
            var plan = new BillSaveForm.Row(null, Map.of("amount", "2"), null, "schedule", null, "first");
            var create = add().withData(add().values(), Map.of("cost", List.of(second, first), "plans", List.of(plan)));
            BillEntryLinks.checkRows(model, create, null);
            var written = store.saveWithIds(model, ORG, USER, create, false);
            var saved = store.detail(model, ORG, USER, written.id());
            long firstId = written.temporaryIds().get("cost").get("first");
            var existing = saved.entries().get("plans").getFirst();
            assertEquals(firstId, existing.parentRowId());
            var existingPlan = new BillSaveForm.Row(existing.id(), existing.values(), null, null, firstId, null);
            var change = update(saved, List.of());
            var edit = change.withData(change.values(), Map.of("cost", List.of(row(firstId, "2"), row(written.temporaryIds().get("cost").get("second"), "2")), "plans", List.of(existingPlan)));
            BillEntryLinks.checkRows(model, edit, saved);
            store.save(model, ORG, USER, edit, false);
            var reordered = store.detail(model, ORG, USER, written.id());
            assertEquals(firstId, reordered.entries().get("cost").getFirst().id());
            assertEquals(firstId, reordered.entries().get("plans").getFirst().parentRowId());
            var orphan = edit.withData(edit.values(), Map.of("cost", List.of(), "plans", List.of(existingPlan)));
            assertThrows(BizException.class, () -> BillEntryLinks.checkRows(model, orphan, reordered));
        });
    }

    @Test
    void previewAndInstallationProtectExistingTablesAndRollbackDdl() {
        assertEquals(2, store.plan(null, initial).size());
        assertFalse(exists(headTable));
        assertThrows(IllegalStateException.class, () -> store.install(null, initial));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            assertTrue(exists(entryTable));
            assertTrue(store.plan(initial, initial).isEmpty());
            store.install(initial, initial);
            assertEquals(COMMENT, database.jdbc.queryForObject("""
                    SELECT col_description(attrelid, attnum) FROM pg_attribute
                    WHERE attrelid = to_regclass(?) AND attname = 'order'
                    """, String.class, "public." + headTable));
            assertThrows(BizException.class, () -> store.install(null, initial));
            assertThrows(BizException.class, () -> store.plan(initial, definition(49, null)));
            database.jdbc.execute("ALTER TABLE public." + headTable + " ADD COLUMN extra text");
            assertThrows(BizException.class, () -> store.plan(initial, initial));
        });
        assertFalse(exists(headTable));
        assertFalse(exists(entryTable));
    }

    @Test
    void wideningPreservesPreparedListAndAggregateReadsOnTheSameConnection() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long id = store.save(initial, ORG, USER, add(), false);
            // 只在本次独占事务的连接上强制首次读取即服务端预编译，避免依赖驱动默认的热身次数。
            database.jdbc.execute((ConnectionCallback<Void>) connection -> {
                connection.unwrap(PGConnection.class).setPrepareThreshold(1);
                return null;
            });
            var query = new BillListForm();
            var before = store.listPage(initial, ORG, USER, query).getRecords().getFirst();
            var saved = store.detail(initial, ORG, USER, id);
            var plans = freezeReads();
            assertEquals(3, plans.size(), "列表、单头和分录均应有可复用的服务端预编译语句");

            var widened = definition(300, null, 20, 4);
            store.install(initial, widened);
            plans.forEach(database.jdbc::execute);
            assertEquals(before, store.listPage(widened, ORG, USER, query).getRecords().getFirst());
            var current = store.detail(widened, ORG, USER, id);
            assertEquals(saved.values(), current.values());
            assertEquals("12345678912345.0100", current.entries().get("cost").getLast().values().get("amount"));
        });
    }

    /** 用原查询名在扩容后直接执行，防止驱动重新编译 SQL 掩盖返回类型变化。 */
    private List<String> freezeReads() {
        // PostgreSQL 在读取行之前就会校验返回类型，空参数足以触发检查。实际字段值由上层查询验证。
        return database.jdbc.queryForList("""
                SELECT format('EXECUTE %I(%s)', name, array_to_string(array_fill('NULL'::text, ARRAY[cardinality(parameter_types)]), ','))
                FROM pg_prepared_statements
                WHERE starts_with(statement, 'SELECT ') AND strpos(statement, ?) > 0 AND strpos(statement, ' AS ') > 0
                """, String.class, headTable);
    }

    @Test
    void wideningChecksOnlyDependentColumnsAtPreviewAndAgainBeforeInstallation() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long id = store.save(initial, ORG, USER, add(), false);
            var target = definition(300, null);
            var table = "public." + headTable;
            var view = table + "_view";
            database.jdbc.execute("CREATE VIEW " + view + " AS SELECT id, cnt FROM " + table);
            assertEquals(1, store.plan(initial, target).size());
            // 预检后新增对扩容列的引用。安装也须在执行 DDL 前拒绝，保留当前事务及数据。
            var dependent = table + "_reason";
            database.jdbc.execute("CREATE VIEW " + dependent + " AS SELECT id, \"order\" FROM " + table);
            var failure = assertThrows(BizException.class, () -> store.plan(initial, target));
            assertTrue(failure.getMsg().contains("扩容字段被视图"), failure::getMsg);
            assertThrows(BizException.class, () -> store.install(initial, target));
            assertEquals(COMMENT, database.jdbc.queryForObject("SELECT \"order\" FROM " + dependent + " WHERE id=?", String.class, id));

            database.jdbc.execute("DROP VIEW " + dependent);
            store.install(initial, target);
            assertTrue(store.plan(target, target).isEmpty());
            assertEquals(COMMENT, store.detail(target, ORG, USER, id).values().get("reason"));
            assertEquals(0, database.jdbc.queryForObject("SELECT cnt FROM " + view + " WHERE id=?", Integer.class, id));
        });
    }

    @Test
    void wideningRejectsColumnTriggersAndPoliciesButLeavesUnrelatedDependenciesIntact() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            var target = definition(300, null);
            var table = "public." + headTable;
            var trigger = " ON " + table + " FOR EACH ROW EXECUTE FUNCTION pg_catalog.suppress_redundant_updates_trigger()";
            database.jdbc.execute("CREATE TRIGGER check_cnt BEFORE UPDATE OF cnt" + trigger);
            database.jdbc.execute("CREATE POLICY visible_cnt ON " + table + " USING (cnt >= 0)");
            assertEquals(1, store.plan(initial, target).size());

            database.jdbc.execute("CREATE TRIGGER check_reason BEFORE UPDATE OF \"order\"" + trigger);
            var blocked = assertThrows(BizException.class, () -> store.plan(initial, target));
            assertTrue(blocked.getMsg().contains("触发器"), blocked::getMsg);
            database.jdbc.execute("DROP TRIGGER check_reason ON " + table);
            assertEquals(1, store.plan(initial, target).size());

            database.jdbc.execute("CREATE POLICY visible_reason ON " + table + " USING (\"order\" IS NOT NULL)");
            var changed = assertThrows(BizException.class, () -> store.install(initial, target));
            assertTrue(changed.getMsg().contains("行级安全策略"), changed::getMsg);
            database.jdbc.execute("DROP POLICY visible_reason ON " + table);
            store.install(initial, target);
            assertTrue(store.plan(target, target).isEmpty());
        });
    }

    @Test
    void upgradePreservesExistingValuesAndChecksKeys() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long id = store.save(initial, ORG, USER, add(), false);
            assertThrows(BizException.class, () -> store.plan(initial, definition(50, true)));
            BillDefinitionForm upgrade = definition(300, false);
            assertEquals(2, store.plan(initial, upgrade).size());
            store.install(initial, upgrade);
            assertTrue(store.plan(upgrade, upgrade).isEmpty());
            assertThrows(BizException.class, () -> store.plan(upgrade, initial));
            var saved = store.detail(upgrade, ORG, USER, id);
            assertEquals(COMMENT, saved.values().get("reason"));
            assertTrue(saved.values().containsKey("extra"));
            assertNull(saved.values().get("extra"));
            database.jdbc.execute("ALTER TABLE public." + entryTable + " DROP CONSTRAINT " + entryTable + "_parent_id_sort_key");
            assertThrows(BizException.class, () -> store.plan(upgrade, upgrade));
        });
    }

    @Test
    void newRequiredMultiReferenceUsesOnlyTheRelationTableAndRejectsExistingOwners() {
        Section head = initial.entities().getFirst();
        var fields = new ArrayList<>(head.fields());
        fields.add(new Field("participants", "participants", "参与人", "MULTI_REFERENCE", "participants", true,
                null, null, null, null, null, "USER", null, null));
        var updated = new Section(head.id(), head.key(), head.name(), head.tableName(), fields);
        var target = new BillDefinitionForm(initial.objectKey(), initial.name(), List.of(updated, initial.entities().getLast()),
                initial.layout(), initial.listFields(), initial.operations(), initial.plugins(), initial.listView());
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            assertFalse(store.plan(initial, target).isEmpty());
            store.install(initial, target);
            assertTrue(exists(headTable + "_refs"));
            assertTrue(store.plan(target, target).isEmpty());
            // 多选值由关联行表达，单头既不创建占位列，也不能尝试设置列级非空约束。
            assertEquals(0, database.jdbc.queryForObject("""
                    SELECT count(*) FROM pg_attribute WHERE attrelid=to_regclass(?) AND attname='participants' AND NOT attisdropped
                    """, Integer.class, "public." + headTable));
        });
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long id = store.save(initial, ORG, USER, add(), false);
            assertThrows(BizException.class, () -> store.plan(initial, target));
            assertThrows(BizException.class, () -> store.install(initial, target));
            assertFalse(exists(headTable + "_refs"));
            assertEquals(COMMENT, store.detail(initial, ORG, USER, id).values().get("reason"));
        });
    }

    @Test
    void ruleOnlyUpgradeRejectsUnrepairableDraftsButKeepsEditableAndUnaffectedRows() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long filled = store.save(initial, ORG, USER, add(), false);
            var empty = new LinkedHashMap<>(add().values());
            empty.put("reason", null);
            long blank = store.save(initial, ORG, USER, add().withData(empty, add().entries()), false);
            var protection = mock(BillPublicationGuard.class);
            var guards = List.of(protection);
            String key = initial.objectKey();
            var ids = Set.of(filled, blank);
            var reason = Set.of("reason");
            var required = new BillRuleForm("mandatory", "提交时填写", true, "reason", "REQUIRED", "SUBMIT", "ALL", List.of(), null, null, null);
            var assign = new BillRuleForm("overwrite", "重新计算", true, "reason", "ASSIGN", null, "ALL", List.of(),
                    new BillRuleForm.Value("LITERAL", null, null, "新值", null, null, null), null, null);
            var lock = new BillRuleForm("lock", "锁定原因", true, "reason", "LOCK", null, "ALL", List.of(), null, null, null);
            // 按单据区分历史保护。可编辑的空白行不影响另一张已填值的受保护单据。
            when(protection.frozenFields(key)).thenReturn(reason);
            when(protection.frozenFields(key, ids)).thenReturn(Map.of(filled, reason));
            assertTrue(store.plan(initial, withRules(required), guards).isEmpty());
            assertThrows(BizException.class, () -> store.plan(initial, withRules(assign), guards));
            assertThrows(BizException.class, () -> store.plan(initial, withRules(lock, required)));
            when(protection.frozenFields(key, ids)).thenReturn(Map.of(blank, reason));
            var failure = assertThrows(BizException.class, () -> store.install(initial, withRules(required), guards));
            assertTrue(failure.getMsg().contains("无法修改"));
            var condition = new BillRuleForm.Test("count", null, "EQ", null, "0");
            var conditional = new BillRuleForm("optional", "按次数填写", true, "reason", "REQUIRED", "SUBMIT", "ALL", List.of(condition), null, null, null);
            assertTrue(store.plan(initial, withRules(conditional), guards).isEmpty());
            var check = new BillRuleForm("blocked", "阻止提交", true, "reason", "CHECK", "SUBMIT", "ALL", List.of(condition), null, null, "次数必须大于零");
            assertTrue(store.plan(initial, withRules(check), guards).isEmpty());
            when(protection.frozenFields(key)).thenReturn(Set.of("count"));
            when(protection.frozenFields(key, ids)).thenReturn(Map.of(blank, Set.of("count")));
            assertThrows(BizException.class, () -> store.plan(initial, withRules(check), guards));
            var both = Set.of("reason", "count");
            when(protection.frozenFields(key)).thenReturn(both);
            when(protection.frozenFields(key, ids)).thenReturn(Map.of(blank, both));
            assertThrows(BizException.class, () -> store.plan(initial, withRules(conditional), guards));
        });
    }

    private BillDefinitionForm withRules(BillRuleForm... rules) {
        return new BillDefinitionForm(initial.objectKey(), initial.name(), initial.entities(), initial.layout(), initial.listFields(), initial.operations(),
                initial.plugins(), initial.listView(), false, null, null, null, null, null, List.of(rules), null);
    }

    @Test
    void fullAggregatePreservesRowIdsClearsValuesAndGuardsScopeAndStatus() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long id = store.save(initial, ORG, USER, add(), false);
            BillRecordVO first = store.detail(initial, ORG, USER, id);
            assertEquals(0, first.version());
            assertEquals("A", first.billStatus());
            assertEquals(add().values(), first.values());
            var rows = first.entries().get("cost");
            assertEquals("0.00", rows.getFirst().values().get("amount"));
            var query = new BillListForm();
            assertEquals(0, store.listPage(initial, ORG + 1, USER, query).getTotal());
            assertEquals(0, store.listPage(initial, ORG, USER + 1, query).getTotal());
            query.setKeyword("%");
            assertEquals(0, store.listPage(initial, ORG, USER, query).getTotal());
            query.setKeyword(first.number());
            var list = store.listPage(initial, ORG, USER, query);
            assertEquals(1, list.getTotal());
            assertEquals(Map.of("reason", COMMENT), list.getRecords().getFirst().values());
            assertTrue(list.getRecords().getFirst().entries().isEmpty());
            assertThrows(BizException.class, () -> store.detail(initial, ORG, USER + 1, id));
            store.requireEditable(initial, ORG, USER, id, 0, false);
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG + 1, USER, id, 0, false));
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG, USER + 1, id, 0, false));
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG, USER, id, 1, false));
            assertThrows(BizException.class, () -> store.save(initial, ORG + 1, USER, update(first, List.of()), false));
            assertThrows(BizException.class, () -> store.delete(initial, ORG, USER + 1, id, 0, values -> {
            }));

            store.save(initial, ORG, USER, update(first, List.of(
                    row(rows.getLast().id(), "8.00"), row(rows.getFirst().id(), "9.00"))), false);
            var changed = store.detail(initial, ORG, USER, id);
            assertEquals(1, changed.version());
            assertEquals(first.number(), changed.number());
            assertNull(changed.values().get("reason"));
            assertEquals(rows.getLast().id(), changed.entries().get("cost").getFirst().id());
            assertEquals("9.00", changed.entries().get("cost").getLast().values().get("amount"));
            assertThrows(BizException.class, () -> store.delete(initial, ORG, USER, id, 0, values -> {
            }));
            store.save(initial, ORG, USER, update(changed, List.of(row(rows.getFirst().id(), "2.00"))), true);
            var submitted = store.detail(initial, ORG, USER, id);
            assertEquals("B", submitted.billStatus());
            assertEquals(1, submitted.entries().get("cost").size());
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG, USER, id, submitted.version(), false));
            assertThrows(BizException.class, () -> store.save(initial, ORG, USER, update(submitted, List.of()), false));
            assertThrows(BizException.class, () -> store.delete(initial, ORG, USER, id, submitted.version(), values -> {
            }));

            long direct = store.save(initial, ORG, USER, add(), true);
            assertEquals("B", store.detail(initial, ORG, USER, direct).billStatus());
            long removable = store.save(initial, ORG, USER, add(), false);
            store.delete(initial, ORG, USER, removable, 0, values -> {
            });
            assertThrows(BizException.class, () -> store.detail(initial, ORG, USER, removable));
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM public." + entryTable + " WHERE parent_id = ?", Integer.class, removable));
        });
    }

    @Test
    void rejectInvalidIdentifiersAndMissingIndexBeforeInstallation() {
        Section head = initial.entities().getFirst();
        var invalid = new Section(head.id(), head.key(), head.name(), "t_verify_bad;select 1", head.fields());
        var unsafe = new BillDefinitionForm(initial.objectKey(), initial.name(), List.of(invalid), null, initial.listFields(), initial.operations(), initial.plugins(), null);
        assertThrows(BizException.class, () -> store.plan(null, unsafe));
        var field = new Field("label", "label", "名称", "TEXT", "order;select 1", false, null, null, null, null, null, null, null, null);
        assertThrows(BizException.class, () -> BillTableFields.column(field));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            database.jdbc.execute("DROP INDEX public.idx_" + headTable + "_owner");
            assertThrows(BizException.class, () -> store.plan(initial, initial));
        });
    }

    @Test
    void batchLookupReturnsOnlyRequestedRecordsOfTheCurrentOwnerAndOrganization() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long own = store.save(initial, ORG, USER, add(), false);
            long otherOwner = store.save(initial, ORG, USER + 1, add(), false);
            long otherOrg = store.save(initial, ORG + 1, USER, add(), false);
            store.save(initial, ORG, USER, add(), false);
            var ids = Set.of(own, otherOwner, otherOrg);
            var projected = store.lookupHeaders(initial, ORG, USER, ids, Set.of(own));
            assertEquals(Set.of(own), projected.keySet());
            assertEquals(store.header(initial, ORG, USER, own).item().number(), projected.get(own).number());
            assertTrue(projected.get(own).editable());
            assertEquals("A", projected.get(own).billStatus());
            assertTrue(store.lookupHeaders(initial, ORG, USER, Set.of(), Set.of()).isEmpty());
        });
    }

    @Test
    void invalidDetailsRollBackMainWriteAndConcurrentSaveUsesActualLockedVersion() throws Exception {
        // 两个连接需要看到相同的已提交夹具；仅在创建成功后清理本次的随机表。
        BillRecordVO first = database.transaction.execute(status -> {
            store.install(null, initial);
            return store.detail(initial, ORG, USER, store.save(initial, ORG, USER, add(), false));
        });
        try {
            BillRecordVO other = database.transaction.execute(status -> store.detail(initial, ORG, USER, store.save(initial, ORG, USER, add(), false)));
            var firstRow = row(first.entries().get("cost").getFirst().id(), "1.00");
            var otherRow = row(other.entries().get("cost").getFirst().id(), "2.00");
            assertInvalid(first, update(first, List.of(firstRow, firstRow)));
            assertInvalid(first, update(first, List.of(otherRow)));
            assertInvalid(first, new BillSaveForm(initial.objectKey(), 1, 1L, first.id(), first.version(), DATE, first.values(), Map.of()));
            database.verifyContention(
                    () -> store.save(initial, ORG, USER, update(first, List.of(firstRow)), false),
                    () -> {
                        // 摘要应立即读到已提交的旧版本，只有后面的保存才等待首个写事务的行锁。
                        assertEquals(first.version(), store.header(initial, ORG, USER, first.id()).item().version());
                        assertThrows(BizException.class, () -> store.header(initial, ORG + 1, USER, first.id()));
                        assertThrows(BizException.class, () -> store.header(initial, ORG, USER + 1, first.id()));
                        var error = assertThrows(BizException.class, () -> store.save(initial, ORG, USER, update(first, List.of()), true));
                        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), error.getCode());
                    });
            var current = database.transaction.execute(status -> store.detail(initial, ORG, USER, first.id()));
            assertEquals(1, current.version());
            assertEquals("A", current.billStatus());
            assertEquals(1, current.entries().get("cost").size());
        } finally {
            database.jdbc.execute("DROP TABLE public." + entryTable + ", public." + headTable);
        }
    }

    @Test
    void backfillLoadsOnlyEditableDocumentsAndResolvesBothScopesOncePerBatch() {
        var model = scoped(new BillDataPolicy(null, List.of("read", "save")));
        var lookups = new LinkedHashMap<String, Integer>();
        UserDataScopeReader scopes = (user, org, resource, action) -> {
            lookups.merge(action, 1, Integer::sum);
            return new DataScope("READ".equals(action), true, Set.of(), user);
        };
        var scopedStore = new BillTableStore(database.jdbc, scopes, null, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long first = store.save(initial, ORG, USER, add(), false);
            long second = store.save(initial, ORG, USER, add(), false);
            long readOnly = store.save(initial, ORG, USER + 1, add(), false);
            long otherOrg = store.save(initial, ORG + 1, USER, add(), false);
            var expected = List.of(store.detail(initial, ORG, USER, first), store.detail(initial, ORG, USER, second));
            var actual = scopedStore.backfillBatch(model, ORG, USER, List.of(second, readOnly, otherOrg, first));
            assertEquals(expected, actual);
            assertEquals(Map.of("READ", 1, "SAVE", 1), lookups);
            assertTrue(store.backfillBatch(initial, ORG, USER, List.of(readOnly, otherOrg)).isEmpty());
        });
    }

    @Test
    void roleScopeRestrictsCountsReferencesAndEveryLockedMutation() {
        var policy = new BillDataPolicy(null, List.of("read", "save", "submit"));
        var model = scoped(policy);
        var read = new DataScope(false, true, Set.of(ORG), USER);
        var save = new DataScope(false, false, Set.of(ORG), USER);
        var submit = new DataScope(false, true, Set.of(), USER);
        UserDataScopeReader scopes = (userId, orgId, resource, action) -> switch (action) {
            case "READ" -> read;
            case "SAVE" -> save;
            case "SUBMIT" -> submit;
            default -> throw new AssertionError("未配置的操作不能解析角色范围");
        };
        var scopedStore = new BillTableStore(database.jdbc, scopes, null, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long same = store.save(initial, ORG, USER + 1, add(), false);
            long remote = store.save(initial, ORG + 1, USER, add(), false);
            long outside = store.save(initial, ORG + 1, USER + 1, add(), false);
            var ids = Set.of(same, remote, outside);
            var page = scopedStore.listPage(model, ORG, USER, new BillListForm());
            assertEquals(2, page.getTotal());
            var access = new BillRuntimeReader.Access(model, 1, USER, ORG, List.of("listPage", "detail", "save", "submit", "delete"), BillFieldAccess.UNRESTRICTED);
            var lookups = new LinkedHashMap<String, Integer>();
            UserDataScopeReader counted = (user, org, key, action) -> {
                lookups.merge(action, 1, Integer::sum);
                return scopes.resolveFor(user, org, key, action);
            };
            var actions = new BillTableStore(database.jdbc, counted, null, null).withRowActions(access, page.getRecords());
            assertEquals(Map.of("READ", 1, "SAVE", 1, "SUBMIT", 1), lookups);
            assertEquals(List.of("save", "push"), actions.stream().filter(row -> row.id() == same).findFirst().orElseThrow().rowActions());
            assertEquals(List.of(), actions.stream().filter(row -> row.id() == remote).findFirst().orElseThrow().rowActions());
            var onlyRead = new BillRuntimeReader.Access(model, 1, USER, ORG, List.of("listPage", "detail"), BillFieldAccess.UNRESTRICTED);
            var submitted = store.save(initial, ORG, USER, add(), true);
            var latest = scopedStore.detail(model, ORG, USER, submitted);
            assertEquals(List.of("push"), scopedStore.withRowActions(onlyRead, List.of(latest)).getFirst().rowActions());
            assertEquals(List.of("push"), scopedStore.withRowActions(access, List.of(latest)).getFirst().rowActions());
            assertEquals(2, scopedStore.lookupHeaders(model, ORG, USER, ids, Set.of()).size());
            assertEquals(Set.of(same), scopedStore.editableIds(model, ORG, USER, ids));
            assertEquals(2, scopedStore.query(model, ORG, USER, new BillQuery(1, 10, null)).total());
            assertEquals(remote, scopedStore.detail(model, ORG, USER, remote).id());
            assertEquals(ORG + 1, scopedStore.header(model, ORG, USER, remote).orgId());
            assertThrows(BizException.class, () -> scopedStore.detail(model, ORG, USER, outside));
            var reader = mock(BillRuntimeReader.class);
            when(reader.access(model.objectKey(), null, "reference"))
                    .thenReturn(new BillRuntimeReader.Access(model, 1, USER, ORG, List.of("listPage", "detail"), BillFieldAccess.UNRESTRICTED));
            var references = new BillObjectReferences(new CodeBillCatalog(List.of()), null, reader, database.jdbc, scopes);
            var ref = new BillObjectRef(model.objectKey(), 1, null, List.of());
            assertEquals(2, references.page(ref, new BillReferenceQuery(1, 1, "", List.copyOf(ids), null, null, null)).total());
            scopedStore.requireAttachmentAccess(model, ORG, USER, remote, false);
            assertThrows(BizException.class, () -> scopedStore.requireAttachmentAccess(model, ORG, USER, outside, false));
            assertThrows(BizException.class, () -> scopedStore.requireAttachmentAccess(model, ORG, USER, remote, true));
            assertThrows(BizException.class, () -> scopedStore.requireWriteAccess(model, ORG, USER, remote, false));
            assertThrows(BizException.class, () -> scopedStore.source(model, ORG, USER, remote, true));
            assertThrows(BizException.class, () -> scopedStore.accumulate(model, ORG, USER, remote, Map.of()));
            assertThrows(BizException.class, () -> scopedStore.requireEditable(model, ORG, USER, same, 0, true));
            assertThrows(BizException.class, () -> scopedStore.delete(model, ORG, USER, same, 0, values -> {
            }));
            var original = scopedStore.detail(model, ORG, USER, same);
            scopedStore.save(model, ORG, USER, update(original, List.of()), false);
            assertEquals(List.of(), scopedStore.withRowActions(access, List.of(original)).getFirst().rowActions());
            var own = scopedStore.detail(model, ORG, USER, store.save(initial, ORG, USER, add(), false));
            var decorated = scopedStore.withRowActions(access, List.of(own)).getFirst()
                    .withAttachments(List.of(), List.of()).withLockedFields(List.of()).withCurrentInstance(null).withLabels(own.entries(), own.labels());
            assertEquals(List.of("save", "submit", "delete", "push"), decorated.rowActions());
            assertEquals(1, scopedStore.header(model, ORG, USER, same).item().version());
            assertEquals(1, store.header(initial, ORG, USER + 1, same).item().version());
            var denied = new BillTableStore(database.jdbc, (user, org, resource, action) -> new DataScope(false, false, Set.of(), user), null, null);
            assertEquals(0, denied.listPage(model, ORG, USER, new BillListForm()).getTotal());
            assertThrows(BizException.class, () -> denied.requireCreate(model, ORG, USER, false));
        });
    }

    private BillDefinitionForm scoped(BillDataPolicy policy) {
        return new BillDefinitionForm(initial.objectKey(), initial.name(), initial.entities(), initial.layout(), initial.listFields(), initial.operations(),
                initial.plugins(), initial.listView(), false, null, null, null, policy, null);
    }

    @Test
    void returnedRowsKeepResubmissionAndInstanceWithOriginalApplicantOnly() {
        var policy = new BillDataPolicy(null, List.of("read", "save", "submit", "delete"));
        var model = new BillDefinitionForm(initial.objectKey(), initial.name(), initial.entities(), initial.layout(), initial.listFields(), initial.operations(),
                initial.plugins(), initial.listView(), true, null, null, null, policy, null);
        var access = new BillRuntimeReader.Access(model, 1, USER, ORG, model.operations(), BillFieldAccess.UNRESTRICTED);
        var scopedStore = new BillTableStore(database.jdbc, (user, org, key, action) -> new DataScope(true, false, Set.of(), user), null, null);
        var rounds = new BillApprovalStore(database.jdbc, scopedStore, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long own = store.save(initial, ORG, USER, add(), false);
            long other = store.save(initial, ORG, USER, add(), false);
            database.jdbc.update("""
                    INSERT INTO t_sys_bill_approval (object_key,bill_id,instance_id,org_id,applicant_id,definition_version,outcome)
                    VALUES (?,?,?,?,?,1,'REJECTED'),(?,?,?,?,?,1,'WITHDRAWN')
                    """, model.objectKey(), own, own, ORG, USER, model.objectKey(), other, other, ORG, USER + 1);
            var records = List.of(scopedStore.detail(model, ORG, USER, own), scopedStore.detail(model, ORG, USER, other));
            var rows = rounds.attach(access, scopedStore.withRowActions(access, records));
            assertEquals(own, rows.getFirst().currentInstanceId());
            assertTrue(rounds.canListRounds(access, own));
            assertEquals(List.of("save", "submit"), rows.getFirst().rowActions());
            assertNull(rows.getLast().currentInstanceId());
            assertFalse(rounds.canListRounds(access, other));
            assertEquals(List.of("save"), rows.getLast().rowActions());
            assertThrows(BizException.class, () -> scopedStore.requireEditable(model, ORG, USER, other, 0, true));
            var original = new BillDefinitionForm(initial.objectKey(), initial.name(), initial.entities(), initial.layout(), initial.listFields(), initial.operations(),
                    initial.plugins(), initial.listView(), true, null, null, null, null, null);
            var creator = new BillRuntimeReader.Access(original, 2, USER, ORG, List.of("listPage", "detail", "save", "submit", "delete"), BillFieldAccess.UNRESTRICTED);
            var afterChange = rounds.attach(creator, scopedStore.withRowActions(creator, records));
            assertEquals(List.of("save", "submit", "push"), afterChange.getFirst().rowActions());
            assertNull(afterChange.getLast().currentInstanceId());
            assertFalse(rounds.canListRounds(creator, other));
            assertEquals(List.of("save", "push"), afterChange.getLast().rowActions());
            store.requireEditable(original, ORG, USER, own, 0, true);
            store.requireEditable(original, ORG, USER, other, 0, false);
            assertThrows(BizException.class, () -> store.requireEditable(original, ORG, USER, other, 0, true));
        });
    }

    @Test
    void ownerSourceCannotBeForgedOrRetrofittedFromAnArbitraryUserField() {
        var model = scoped(new BillDataPolicy("owner", List.of("read")));
        BillDataPolicies.validate(model);
        var owner = BillDescriptors.published(model, 1).fields().stream().filter(item -> item.id().equals("owner")).findFirst().orElseThrow();
        assertFalse(owner.writable());
        assertTrue(owner.defaulted());
        assertThrows(BizException.class, () -> BillDataPolicies.validate(scoped(new BillDataPolicy("reason", List.of("read")))));
        assertThrows(BizException.class, () -> BillDataPolicies.validate(scoped(new BillDataPolicy("money", List.of("read")))));
        assertThrows(BizException.class, () -> BillDataPolicies.validate(scoped(new BillDataPolicy(null, List.of("other")))));
        var input = new LinkedHashMap<String, Object>();
        BillDataPolicies.initializeOwner(model, USER, input, null);
        assertEquals(Long.toString(USER), input.get("owner"));
        BillDataPolicies.requireOwner(model, USER, input, null);
        assertThrows(BizException.class, () -> BillDataPolicies.requireOwner(model, USER + 1, input, null));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.install(null, initial);
            long id = store.save(initial, ORG, USER, add(), false);
            var previous = store.detail(initial, ORG, USER, id);
            assertThrows(BizException.class, () -> BillDataPolicies.requireOwner(model, USER, input, previous));
            assertThrows(BizException.class, () -> store.plan(initial, model));
            assertThrows(BizException.class, () -> store.install(initial, model));
        });
    }

    private void assertInvalid(BillRecordVO previous, BillSaveForm form) {
        assertThrows(BizException.class, () -> database.transaction.execute(status -> store.save(initial, ORG, USER, form, false)));
        assertEquals(previous, database.transaction.execute(status -> store.detail(initial, ORG, USER, previous.id())));
    }

    private boolean exists(String name) {
        return Boolean.TRUE.equals(database.jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + name));
    }

    private BillDefinitionForm definition(int length, Boolean required) {
        return definition(length, required, 16, 2);
    }

    private BillDefinitionForm definition(int length, Boolean required, int precision, int scale) {
        List<Field> fields = new ArrayList<>(List.of(
                new Field("reason", "reason", COMMENT, "TEXT", "order", false, length, null, null, null, null, null, null, null),
                new Field("count", "count", "次数", "INTEGER", "cnt", false, null, null, null, null, null, null, null, null),
                new Field("flag", "flag", "借款", "BOOLEAN", "flag", false, null, null, null, null, null, null, null, null),
                new Field("date", "date", "开始日期", "DATE", "start_date", false, null, null, null, null, null, null, null, null),
                new Field("item", "item", "类别", "BASIC", "item", false, null, null, null, "TYPES", null, null, null, null),
                new Field("owner", "owner", "申请人", "USER", "owner", false, null, null, null, null, null, null, null, null),
                new Field("dept", "dept", "部门", "ORG", "department", false, null, null, null, null, null, null, null, null)));
        if (required != null) {
            fields.add(new Field("extra", "extra", "备注", "TEXT", "extra", required, null, null, null, null, null, null, null, null));
        }
        Section head = new Section("headId", "head", "申请", headTable, fields);
        Field amount = new Field("money", "amount", "金额", "DECIMAL", "amount", true, null, precision, scale, null, null, null, null, null);
        Section detail = new Section("entries", "cost", "费用", entryTable, List.of(amount));
        return new BillDefinitionForm("verify.office.sample", "申请", List.of(head, detail), null, List.of("reason"), List.of("save", "submit", "delete"), List.of(), null);
    }

    private BillSaveForm add() {
        Map<String, Object> values = Map.of("reason", COMMENT, "count", "0", "date", DATE.toString(), "flag", false,
                "item", "71", "owner", "3452345245234523456", "dept", "9");
        return new BillSaveForm(initial.objectKey(), 1, 1L, null, null, DATE, values,
                Map.of("cost", List.of(row(null, "0.00"), row(null, "12345678912345.01"))));
    }

    private BillSaveForm update(BillRecordVO source, List<BillSaveForm.Row> rows) {
        var values = new LinkedHashMap<>(source.values());
        values.put("reason", null);
        return new BillSaveForm(initial.objectKey(), 1, 1L, source.id(), source.version(), DATE, values, Map.of("cost", rows));
    }

    private BillSaveForm.Row row(Long id, String amount) {
        return new BillSaveForm.Row(id, Map.of("amount", amount));
    }
}
