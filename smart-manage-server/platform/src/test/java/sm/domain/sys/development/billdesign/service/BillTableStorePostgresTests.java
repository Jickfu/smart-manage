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

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    private final BillTableStore store = new BillTableStore(database.jdbc);
    private final BillDefinitionForm initial = definition(50, null);

    @BeforeEach
    void requireVerificationDatabase() {
        assertTrue(database.jdbc.queryForObject("SELECT current_database()", String.class).startsWith("smart_manage_verify_"));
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
            store.requireEditable(initial, ORG, USER, id, 0);
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG + 1, USER, id, 0));
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG, USER + 1, id, 0));
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG, USER, id, 1));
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
            assertThrows(BizException.class, () -> store.requireEditable(initial, ORG, USER, id, submitted.version()));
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
            assertEquals(List.of(store.header(initial, ORG, USER, own)), store.headers(initial, ORG, USER, ids));
            assertTrue(store.headers(initial, ORG, USER, Set.of()).isEmpty());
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
                        assertEquals(first.version(), store.header(initial, ORG, USER, first.id()).version());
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

    private void assertInvalid(BillRecordVO previous, BillSaveForm form) {
        assertThrows(BizException.class, () -> database.transaction.execute(status -> store.save(initial, ORG, USER, form, false)));
        assertEquals(previous, database.transaction.execute(status -> store.detail(initial, ORG, USER, previous.id())));
    }

    private boolean exists(String name) {
        return Boolean.TRUE.equals(database.jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + name));
    }

    private BillDefinitionForm definition(int length, Boolean required) {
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
        Field amount = new Field("money", "amount", "金额", "DECIMAL", "amount", true, null, 16, 2, null, null, null, null, null);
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
