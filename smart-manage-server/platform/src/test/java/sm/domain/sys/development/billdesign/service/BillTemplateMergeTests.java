package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillTemplateMergeTests {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void combinesIndependentInsertionsByStableFieldIdAndKeepsLocalStorage() {
        var base = model("base", "from", "to", "days");
        var local = model("local", "from", "city", "to", "days");
        var next = model("base", "from", "to", "amount", "days");
        var merge = new BillTemplateMerge(json, Map.of());
        var result = merge.accept(merge.compare(base, local, next), Map.of());
        var entity = result.entities().getFirst();
        assertEquals("demo.office.local", result.objectKey());
        assertEquals("t_demo_local", entity.tableName());
        assertEquals(List.of("from", "city", "to", "amount", "days"), entity.fields().stream().map(BillDefinitionForm.Field::id).toList());
        assertTrue(merge.changes().stream().noneMatch(change -> "CONFLICT".equals(change.action()) || change.path().contains("tableName")));
    }

    @Test
    void acceptsOnlyCompleteConflictChoicesAndCanKeepAnEditedFieldRemovedUpstream() {
        var base = model("base", "from", "days", "to");
        var local = json.readValue(json.writeValueAsString(model("local", "from", "days", "to"))
                .replace("标题days", "本地天数"), BillDefinitionForm.class);
        var next = model("base", "from", "to");
        var merge = new BillTemplateMerge(json, Map.of());
        var candidate = merge.compare(base, local, next);
        assertThrows(BizException.class, () -> merge.accept(candidate, Map.of()));
        String path = "entities[header].fields[days]";
        var unknown = new BillTemplateMerge(json, Map.of(path, "LOCAL", "objectKey", "TEMPLATE"));
        assertThrows(BizException.class, () -> unknown.accept(unknown.compare(base, local, next), Map.of()));
        var keep = new BillTemplateMerge(json, Map.of(path, "LOCAL"));
        var result = keep.accept(keep.compare(base, local, next), Map.of());
        assertEquals("本地天数", result.entities().getFirst().fields().get(1).name());
        var remove = new BillTemplateMerge(json, Map.of(path, "TEMPLATE"));
        assertEquals(2, remove.accept(remove.compare(base, local, next), Map.of()).entities().getFirst().fields().size());
    }

    @Test
    void onlyIncomingNewSectionsMayReceiveTableMappings() {
        var base = model("base", "from");
        var local = withEntry(model("local", "from"), "custom", "本地费用", "t_demo_local_trip_cost");
        var next = withEntry(base, "costs", "费用明细", "t_demo_base_trip_cost");
        var merge = new BillTemplateMerge(json, Map.of());
        var candidate = merge.compare(base, local, next);
        assertEquals("t_demo_local_trip_cost", merge.newTables().getFirst().tableName());
        assertThrows(BizException.class, () -> merge.accept(candidate, Map.of()));
        assertThrows(BizException.class, () -> merge.accept(candidate, Map.of("costs", "t_demo_new", "custom", "t_demo_changed")));
        var result = merge.accept(candidate, Map.of("costs", "t_demo_new"));
        assertEquals("t_demo_new", result.entities().stream().filter(section -> "costs".equals(section.id())).findFirst().orElseThrow().tableName());
        assertEquals("t_demo_local_trip_cost", result.entities().stream().filter(section -> "custom".equals(section.id())).findFirst().orElseThrow().tableName());
    }

    @Test
    void aLocallyRemovedSectionReceivesATableOnlyIfItIsRestored() {
        var local = model("local", "from");
        var base = withEntry(model("base", "from"), "costs", "费用", "t_demo_base_trip_cost");
        var next = withEntry(model("base", "from"), "costs", "实际费用", "t_demo_base_trip_cost");
        String path = "entities[costs]";
        var skip = new BillTemplateMerge(json, Map.of(path, "LOCAL"));
        var result = skip.compare(base, local, next);
        assertEquals(path, skip.newTables().getFirst().conflictPath());
        assertEquals(1, skip.accept(result, Map.of()).entities().size());
        assertThrows(BizException.class, () -> skip.accept(result, Map.of("costs", "t_demo_new")));
        var restore = new BillTemplateMerge(json, Map.of(path, "TEMPLATE"));
        assertEquals("t_demo_new", restore.accept(restore.compare(base, local, next), Map.of("costs", "t_demo_new")).entities().getLast().tableName());
    }

    private BillDefinitionForm withEntry(BillDefinitionForm model, String id, String name, String table) {
        var root = json.valueToTree(model);
        var sections = (tools.jackson.databind.node.ArrayNode) root.path("entities");
        sections.addObject().put("id", id).put("key", "tripCost").put("tableName", table).put("name", name).putArray("fields");
        return json.treeToValue(root, BillDefinitionForm.class);
    }

    @Test
    void concurrentReordersNeedOneExplicitDecision() {
        var base = model("base", "from", "to", "days");
        var local = model("local", "to", "from", "days");
        var next = model("base", "days", "to", "from");
        var merge = new BillTemplateMerge(json, Map.of("entities[header].fields.@order", "TEMPLATE"));
        var result = merge.accept(merge.compare(base, local, next), Map.of());
        assertEquals(next.entities().getFirst().fields(), result.entities().getFirst().fields());
    }

    @Test
    void combinesMovingControlWithIndependentStyleEdit() {
        var base = positioned("base", "first", false);
        var local = positioned("local", "second", false);
        var next = positioned("base", "first", true);
        var merge = new BillTemplateMerge(json, Map.of());
        var panels = merge.accept(merge.compare(base, local, next), Map.of()).layout().children();
        assertTrue(panels.getFirst().children().isEmpty());
        assertTrue(panels.get(1).children().getFirst().bold());
        assertTrue(panels.getLast().children().isEmpty());
    }

    @Test
    void conflictingMovesChooseOneParentWithoutDuplicatingControl() {
        var base = positioned("base", "first", false);
        var local = positioned("local", "second", true);
        var next = positioned("base", "third", false);
        var preview = new BillTemplateMerge(json, Map.of());
        var candidate = preview.compare(base, local, next);
        assertThrows(BizException.class, () -> preview.accept(candidate, Map.of()));
        var parent = preview.changes().stream().filter(change -> "CONFLICT".equals(change.action())).findFirst().orElseThrow();
        assertEquals("字段面板（second）", parent.local());
        assertEquals("字段面板（third）", parent.incoming());
        for (String choice : List.of("LOCAL", "TEMPLATE")) {
            var merge = new BillTemplateMerge(json, Map.of("layout.children[input].@parent", choice));
            var panels = merge.accept(merge.compare(base, local, next), Map.of()).layout().children();
            assertEquals(1, panels.stream().mapToInt(panel -> panel.children().size()).sum());
            var field = panels.get("LOCAL".equals(choice) ? 1 : 2).children().getFirst();
            assertEquals("input", field.id());
            assertTrue(field.bold());
        }
    }

    @Test
    void incompatibleParentChangesRequireChoosingAnIntactLayout() {
        var base = nested("base", null);
        var local = nested("local", "first");
        var next = nested("base", "second");
        var preview = new BillTemplateMerge(json, Map.of());
        var candidate = preview.compare(base, local, next);
        assertThrows(BizException.class, () -> preview.accept(candidate, Map.of()));
        var merge = new BillTemplateMerge(json, Map.of("layout", "TEMPLATE"));
        assertEquals(next.layout(), merge.accept(merge.compare(base, local, next), Map.of()).layout());
    }

    @Test
    void combinesIndependentFirstRulesAndCommandsByStableId() {
        var base = model("base", "from");
        var local = withRuleAndCommand("local", "ours");
        var next = withRuleAndCommand("base", "theirs");
        var merge = new BillTemplateMerge(json, Map.of());
        var merged = merge.accept(merge.compare(base, local, next), Map.of());
        assertEquals(List.of("theirs", "ours"), merged.rules().stream().map(rule -> rule.id()).toList());
        assertEquals(List.of("theirs", "ours"), merged.commands().stream().map(command -> command.id()).toList());
    }

    private BillDefinitionForm positioned(String key, String parent, boolean bold) {
        ObjectNode root = json.valueToTree(model(key, "from"));
        var panels = root.putObject("layout").put("id", "root").put("type", "Flex").putArray("children");
        for (String id : List.of("first", "second", "third")) {
            var children = panels.addObject().put("id", id).put("type", "FieldPanel").put("title", "字段面板").putArray("children");
            if (id.equals(parent)) {
                children.addObject().put("id", "input").put("type", "Field").put("fieldId", "from").put("bold", bold);
            }
        }
        return json.treeToValue(root, BillDefinitionForm.class);
    }

    private BillDefinitionForm nested(String key, String parent) {
        ObjectNode root = json.valueToTree(model(key, "from"));
        var children = root.putObject("layout").put("id", "root").put("type", "Flex").putArray("children");
        var first = children.addObject().put("id", parent == null ? "first" : parent).put("type", "Flex").putArray("children");
        (parent == null ? children : first).addObject().put("id", "second".equals(parent) ? "first" : "second").put("type", "Flex").putArray("children");
        return json.treeToValue(root, BillDefinitionForm.class);
    }

    private BillDefinitionForm withRuleAndCommand(String key, String id) {
        ObjectNode root = json.valueToTree(model(key, "from"));
        root.putArray("rules").addObject().put("id", id);
        root.putArray("commands").addObject().put("id", id);
        return json.treeToValue(root, BillDefinitionForm.class);
    }

    private BillDefinitionForm model(String key, String... fields) {
        var root = json.createObjectNode();
        root.put("objectKey", "demo.office." + key);
        root.put("name", "请假申请");
        var entity = root.putArray("entities").addObject();
        entity.put("id", "header").put("key", "head").put("tableName", "t_demo_" + key).put("name", "单头");
        var items = entity.putArray("fields");
        for (String id : fields) {
            items.addObject().put("id", id).put("name", "标题" + id).put("key", id).put("column", id).put("type", "TEXT");
        }
        return json.treeToValue(root, BillDefinitionForm.class);
    }
}
