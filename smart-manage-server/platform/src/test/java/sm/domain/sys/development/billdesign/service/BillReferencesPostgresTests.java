package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.billdesign.contract.BillDocument.Reference;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.formula.service.DefaultFormulaCatalog;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillReferencesPostgresTests {
    private static final String MODEL = """
        {"objectKey":"verify.travel.visit","name":"出差","operations":["save","submit"],"plugins":[],"listFields":["choices","apps"],
        "listView":{"columns":[{"id":"cc","path":"choices"},{"id":"ca","path":"apps"}],"quick":[],"common":["apps"],"advanced":["roles"],"fixedFilters":[],"defaultFilters":[]},
        "entities":[
            {"id":"header","key":"head","name":"基本信息","tableName":"t_verify_visit","fields":[
                {"id":"person","key":"person","name":"申请人","type":"USER","column":"person_id"},
                {"id":"department","key":"department","name":"任职组织","type":"ORG","column":"org_ref","rules":{"filter":{"attribute":"member","operator":"EQ","fieldId":"person"}}},
                {"id":"app","key":"app","name":"来源应用","type":"REFERENCE","target":"APP","column":"app_id","rules":{"filter":{"attribute":"number","operator":"PREFIX","value":"bas"}}},
                {"id":"apps","key":"apps","name":"相关应用","type":"MULTI_REFERENCE","target":"APP","column":"app_ids","rules":{"display":"both","maxCount":3}},
                {"id":"kind","key":"kind","name":"类别","type":"ENUM","column":"kind","options":[{"value":"travel","label":"出差"}]},
                {"id":"choices","key":"choices","name":"方式","type":"MULTI_ENUM","column":"choices","options":[{"value":"air","label":"飞机"},{"value":"rail","label":"高铁"}]}]},
            {"id":"cost","key":"items","name":"明细","tableName":"t_verify_visit_item","fields":[
                {"id":"prefix","key":"prefix","name":"前缀","type":"TEXT","column":"prefix"},
                {"id":"roles","key":"roles","name":"用途","type":"MULTI_REFERENCE","target":"BASIC","category":"VERIFY_ROLES","column":"roles",
                "rules":{"filter":{"attribute":"number","operator":"PREFIX","fieldId":"prefix"}}}]}]}
        """;
    private final JsonMapper json = JsonMapper.builder().build();
    private final BillDefinitionForm model = json.readValue(MODEL, BillDefinitionForm.class);
    private final PostgresWriteFixture database = new PostgresWriteFixture();
    private final BillTableStore store = new BillTableStore(database.jdbc, null, null, null);
    private final BillReferences references = new BillReferences(database.jdbc, new BillObjectReferences(new CodeBillCatalog(List.of()), null, null, database.jdbc, null));

    @BeforeEach
    void requireIsolatedDatabase() {
        assertTrue(database.jdbc.queryForObject("SELECT current_database()", String.class).startsWith("smart_manage_verify_"));
    }

    @Test
    void optionsAndValidationShareTheSameScopeAndFilters() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            var form = query("department");
            assertThrows(BizException.class, () -> references.options(model, form, 1, 1));
            form.setFilterValue("1");
            assertEquals(1L, references.options(model, form, 1, 1).getRecords().getFirst().id());
            assertEquals(0L, references.options(model, form, 99999, 1).getTotal());
            var app = query("app");
            assertEquals("base", references.options(model, app, 1, 1).getRecords().getFirst().number());
            app.setIds(List.of(30L));
            assertEquals(0L, references.options(model, app, 1, 1).getTotal());
            var role = query("roles");
            role.setFilterValue("TIP");
            assertEquals(1L, references.options(model, role, 1, 1).getTotal());
            var valid = create();
            references.validate(model, valid, 1, null);
            assertThrows(BizException.class, () -> references.validate(model, valid, 900, null));
            valid.values().put("app", "30");
            assertThrows(BizException.class, () -> references.validate(model, valid, 1, null));
            valid.values().put("app", "31");
            valid.entries().get("items").getFirst().values().put("prefix", "TIP");
            assertThrows(BizException.class, () -> references.validate(model, valid, 1, null));
        });
    }

    @Test
    void lockedObjectFilterChecksNameBindingAndDoesNotTreatAnotherConditionAsRemovingTheFilter() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var source = MODEL.replace("\"target\":\"APP\",\"column\":\"app_id\"", """
                    "target":"BILL","objectRef":{"objectKey":"verify.travel.plan","version":1},"column":"app_id"
                    """).replace("\"filter\":{\"attribute\":\"number\",\"operator\":\"PREFIX\",\"value\":\"bas\"}",
                    "\"readOnly\":true,\"filter\":{\"attribute\":\"name\",\"operator\":\"EQ\",\"value\":\"31\"}");
            var locked = json.readValue(source, BillDefinitionForm.class);
            store.install(null, locked);
            var request = create();
            store.save(locked, 1, 1, new BillSaveForm(locked.objectKey(), 1, 1L, null, null, request.bizDate(), request.values(), Map.of("items", List.of())), false);
            var rename = json.readValue(source.replace("\"version\":1", "\"version\":1,\"nameFieldId\":\"reason\""), BillDefinitionForm.class);
            assertThrows(BizException.class, () -> store.plan(locked, rename));
            var linked = json.readValue(source.replace("\"value\":\"31\"", "\"fieldId\":\"kind\""), BillDefinitionForm.class);
            assertThrows(BizException.class, () -> store.plan(locked, linked));
            var relaxed = json.readValue(source.replace(",\"filter\":{\"attribute\":\"name\",\"operator\":\"EQ\",\"value\":\"31\"}", ""), BillDefinitionForm.class);
            assertTrue(store.plan(locked, relaxed).isEmpty());
        });
    }

    @Test
    void lockedReferenceChecksNewScopeOnlyForDraftsRequiringSubmission() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            store.install(null, model);
            var locked = withRules(Map.of("app", """
                    {"readOnly":true,"filter":{"attribute":"id","operator":"EQ","value":"31"}}
                    """));
            var narrowed = withRules(Map.of("app", """
                    {"readOnly":true,"defaultValue":"30","filter":{"attribute":"id","operator":"EQ","value":"30"}}
                    """));
            var request = create();
            var empty = new BillSaveForm(model.objectKey(), 1, 1L, null, null, request.bizDate(), request.values(), Map.of("items", List.of()));
            store.save(model, 1, 1, empty, true);
            assertTrue(store.plan(model, narrowed).isEmpty());
            long id = store.save(model, 1, 1, empty, false);
            store.install(model, locked);
            assertTrue(assertThrows(BizException.class, () -> store.plan(locked, narrowed)).getMessage().contains("来源应用"));
            assertThrows(BizException.class, () -> store.install(locked, narrowed));
            assertEquals("31", store.detail(locked, 1, 1, id).values().get("app"));
            var saveOnly = new BillDefinitionForm(narrowed.objectKey(), narrowed.name(), narrowed.entities(), null, narrowed.listFields(), List.of("save"), List.of(), narrowed.listView());
            assertTrue(store.plan(locked, saveOnly).isEmpty());
            assertThrows(BizException.class, () -> store.plan(saveOnly, narrowed));
        });
    }

    @Test
    void lockedDetailReferencesRespectEditableSourcesAndActualOwningOrganization() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            store.install(null, model);
            store.save(model, 1, 1, create(), false);
            String lockedRoles = """
                    {"readOnly":true,"filter":{"attribute":"name","operator":"EQ","fieldId":"prefix"}}
                    """;
            var adjustable = withRules(Map.of("roles", lockedRoles));
            var fixed = withRules(Map.of("roles", lockedRoles, "prefix", "{\"readOnly\":true}"));
            store.install(model, adjustable);
            assertTrue(assertThrows(BizException.class, () -> store.plan(adjustable, fixed)).getMessage().contains("用途"));
            var lockedPerson = withRules(Map.of("person", "{\"readOnly\":true}"));
            assertTrue(store.plan(adjustable, lockedPerson).isEmpty());
            // 同一个人只在第一个组织具有有效任职，不能复用另一个组织的校验结果。
            store.save(adjustable, 900, 1, create(), false);
            assertTrue(assertThrows(BizException.class, () -> store.plan(adjustable, lockedPerson)).getMessage().contains("申请人"));
        });
    }

    private BillDefinitionForm withRules(Map<String, String> rules) {
        var root = json.readTree(MODEL);
        for (var section : root.get("entities")) {
            for (var field : section.get("fields")) {
                String replacement = rules.get(field.get("id").asString());
                if (replacement != null) {
                    ((ObjectNode) field).set("rules", json.readTree(replacement));
                }
            }
        }
        var changed = json.treeToValue(root, BillDefinitionForm.class);
        BillFieldChecks.publish(changed);
        return changed;
    }

    @Test
    void relationalSelectionsRoundTripWithOrderLabelsAndStableDetailIdentity() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            assertEquals(4, store.plan(null, model).size());
            store.install(null, model);
            assertTrue(store.plan(model, model).isEmpty());
            var initial = create();
            long id = store.save(model, 1, 1, initial, false);
            var saved = store.detail(model, 1, 1, id);
            assertEquals(initial.values(), saved.values());
            var projection = references.decorate(model, List.of(saved), 1).getFirst();
            assertEquals("base、monitor", projection.labels().get("apps.number"));
            assertEquals("系统管理", projection.labels().get("apps.31.name"));
            assertEquals("路费", projection.entries().get("items").getFirst().labels().get("roles"));
            assertEquals(List.of("31", "30"), store.listPage(model, 1, 1, new BillListForm()).getRecords().getFirst().values().get("apps"));
            var list = query("apps");
            list.setScope("LIST");
            assertEquals(2L, references.options(model, list, 1, 1).getTotal());
            assertEquals(0L, references.options(model, list, 1, 2).getTotal());
            assertEquals(0L, references.options(model, list, 2, 1).getTotal());
            var restricted = json.readValue(MODEL.replace("\"fixedFilters\":[]", "\"fixedFilters\":[{\"path\":\"apps\",\"operator\":\"IN\",\"values\":[\"32\"]}]"), BillDefinitionForm.class);
            assertEquals(0L, references.options(restricted, list, 1, 1).getTotal());
            list.setFieldId("roles");
            assertEquals(2L, references.options(model, list, 1, 1).getTotal());
            list.setFieldId("person");
            assertThrows(BizException.class, () -> references.options(model, list, 1, 1));

            var details = saved.entries().get("items");
            var kept = details.getLast();
            var values = new HashMap<>(saved.values());
            values.put("apps", List.of("30", "31"));
            values.put("choices", List.of());
            var update = update(saved, values, List.of(new BillSaveForm.Row(kept.id(), kept.values())));
            store.save(model, 1, 1, update, false);
            var edited = store.detail(model, 1, 1, id);
            assertEquals(kept.id(), edited.entries().get("items").getFirst().id());
            assertEquals(values, edited.values());
            assertEquals(1, database.jdbc.queryForObject("SELECT count(*) FROM t_verify_visit_item_refs", Integer.class));
            store.delete(model, 1, 1, id, edited.version(), ignored -> {
            });
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_verify_visit_item_refs", Integer.class));
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_verify_visit_refs", Integer.class));
        });
    }

    @Test
    void documentResolvesStoredReferencesInOrderWithoutParsingDisplayLabels() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            database.jdbc.update("""
                    INSERT INTO t_sys_basic_data_item(id,category_id,number,name,number_path,name_path,is_leaf)
                    VALUES (904,901,'ROAD_OTHER','过路、停车','ROAD_OTHER','过路、停车',true)
                    """);
            store.install(null, model);
            var writer = new BillRuntimeWriter(store, new BillPlugins(List.of(), List.of(), List.of()), new DefaultFormulaCatalog(), references, new DefaultListableBeanFactory().getBeanProvider(BillMutationListener.class));
            var operations = new MetadataBillOperations(store, references, writer);
            var access = new BillRuntimeReader.Access(model, 1, 1, 1, List.of("listPage", "detail", "save"), BillFieldAccess.UNRESTRICTED);
            var initial = create();
            var rows = List.of(Map.<String, Object>of("prefix", "ROAD", "roles", List.of("904", "902")),
                    initial.entries().get("items").getLast().values());
            var draft = new BillDraft(1, initial.bizDate(), initial.values(), Map.of("items", rows));
            long id = operations.createDraft(access, draft);
            var saved = store.detail(model, 1, 1, id);
            database.jdbc.update("UPDATE t_sys_basic_data_item SET enabled=false WHERE id=902");
            database.jdbc.update("DELETE FROM t_sys_basic_data_item WHERE id=903");

            var document = operations.read(access, id, false);
            assertEquals(initial.values(), document.head().values());
            var app = new Reference(31, "base", "系统管理");
            assertEquals(List.of(app), document.head().references().get("app"));
            assertEquals(List.of(app, new Reference(30, "monitor", "运维中心")), document.head().references().get("apps"));
            var items = document.entries().get("items");
            assertEquals(saved.entries().get("items").getFirst().id(), items.getFirst().id());
            assertEquals(List.of(new Reference(904, "ROAD_OTHER", "过路、停车"), new Reference(902, "ROAD", "路费")),
                    items.getFirst().data().references().get("roles"));
            assertEquals(List.of(new Reference(903, null, null)), items.getLast().data().references().get("roles"));
            assertThrows(BizException.class, () -> operations.createDraft(access, draft));
        });
    }

    @Test
    void inactiveHistoricalValuesAreReadableButCannotBeAddedOrSubmitted() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            store.install(null, model);
            var initial = create();
            long id = store.save(model, 1, 1, initial, false);
            var saved = store.detail(model, 1, 1, id);
            database.jdbc.update("UPDATE t_sys_basic_data_item SET enabled=false WHERE id=902");
            var display = references.decorate(model, List.of(saved), 1).getFirst();
            assertEquals("路费", display.entries().get("items").getFirst().labels().get("roles"));
            var rows = saved.entries().get("items").stream().map(item -> new BillSaveForm.Row(item.id(), item.values())).toList();
            var updated = update(saved, saved.values(), rows);
            references.validate(model, updated, 1, saved);
            assertThrows(BizException.class, () -> references.validate(model, updated, 1, null));
            assertThrows(BizException.class, () -> references.validate(model, initial, 1, null));
            var role = query("roles");
            role.setFilterValue("ROAD");
            assertEquals(0L, references.options(model, role, 1, 1).getTotal());
        });
    }

    @Test
    void existingRowsGainAnEmptySelectionWhenReferencesAreAdded() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var original = model.entities().stream().map(entity -> new Section(entity.id(), entity.key(), entity.name(), entity.tableName(),
                    entity.fields().stream().filter(field -> !BillTableFields.relation(field)).toList())).toList();
            var old = new BillDefinitionForm(model.objectKey(), model.name(), original, null, List.of("choices"), model.operations(), List.of(), null);
            store.install(null, old);
            var initial = create();
            initial.values().remove("apps");
            initial.entries().get("items").forEach(row -> row.values().remove("roles"));
            long id = store.save(old, 1, 1, initial, false);
            assertEquals(2, store.plan(old, model).size());
            store.install(old, model);
            var saved = store.detail(model, 1, 1, id);
            assertEquals(List.of(), saved.values().get("apps"));
            assertEquals(List.of(), saved.entries().get("items").getFirst().values().get("roles"));
            assertEquals("travel", saved.values().get("kind"));
        });
    }

    @Test
    void publicationCannotRetargetAnInstalledReferenceOrReuseAnOccupiedRelationTable() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.execute("CREATE TABLE public.t_verify_visit_refs (id bigint)");
            assertThrows(BizException.class, () -> store.plan(null, model));
            database.jdbc.execute("DROP TABLE public.t_verify_visit_refs");
            store.install(null, model);
            var changed = json.readValue(MODEL.replace("\"APP\"", "\"ORG\""), BillDefinitionForm.class);
            assertThrows(BizException.class, () -> store.plan(model, changed));
            var invalid = json.readValue(MODEL.replace("\"air\"", "\"flight\""), BillDefinitionForm.class);
            assertThrows(BizException.class, () -> store.plan(model, invalid));
            database.jdbc.execute("ALTER TABLE public.t_verify_visit_refs ADD COLUMN other integer");
            assertThrows(BizException.class, () -> store.plan(model, model));
        });
    }

    private void seed() {
        database.jdbc.update("INSERT INTO t_sys_basic_data_category(id,number,name,domain_id) SELECT 901,'VERIFY_ROLES','验证分类',id FROM t_sys_domain WHERE number='sys'");
        database.jdbc.update("""
            INSERT INTO t_sys_basic_data_item(id,category_id,number,name,number_path,name_path,is_leaf)
            VALUES (902,901,'ROAD','路费','ROAD','路费',true),(903,901,'TIP','补贴','TIP','补贴',true)
            """);
        BillFieldChecks.publish(model);
        references.checkCategories(model, true);
    }

    private BillReferenceForm query(String id) {
        var form = new BillReferenceForm();
        form.setFieldId(id);
        return form;
    }

    private BillSaveForm create() {
        Map<String, Object> values = Map.of("person", "1", "department", "1", "app", "31", "apps", List.of("31", "30"), "kind", "travel", "choices", List.of("rail", "air"));
        var rows = List.of(new BillSaveForm.Row(null, Map.of("prefix", "ROAD", "roles", List.of("902"))), new BillSaveForm.Row(null, Map.of("prefix", "TIP", "roles", List.of("903"))));
        var form = new BillSaveForm(model.objectKey(), 1, 1L, null, null, LocalDate.of(2026, 12, 1), values, Map.of("items", rows));
        return BillValues.prepare(model, form, false, 1, null, references);
    }

    private BillSaveForm update(BillRecordVO old, Map<String, Object> values, List<BillSaveForm.Row> rows) {
        var form = new BillSaveForm(model.objectKey(), 1, 1L, old.id(), old.version(), old.bizDate(), values, Map.of("items", rows));
        return BillValues.prepare(model, form, false, 1, old, references);
    }
}
