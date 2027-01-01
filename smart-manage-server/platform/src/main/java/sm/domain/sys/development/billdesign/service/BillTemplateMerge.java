package sm.domain.sys.development.billdesign.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillTemplateVO.Change;
import sm.domain.sys.development.billdesign.model.vo.BillTemplateVO.NewTable;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 仅比较同一模板的两个不可变快照与当前草稿。选项只决定取值，调用方不提供合并后的定义。 */
final class BillTemplateMerge {
    private final JsonMapper json;
    private final Map<String, String> choices;
    private final List<Change> changes = new ArrayList<>();
    private final List<NewTable> newTables = new ArrayList<>();
    private final Set<String> conflicts = new HashSet<>();

    BillTemplateMerge(JsonMapper json, Map<String, String> choices) {
        this.json = json;
        this.choices = choices == null ? Map.of() : choices;
    }

    List<Change> changes() {
        return List.copyOf(changes);
    }

    List<NewTable> newTables() {
        return List.copyOf(newTables);
    }

    JsonNode compare(BillDefinitionForm base, BillDefinitionForm local, BillDefinitionForm next) {
        var incoming = normalized(next, local);
        var result = merge("", json.valueToTree(normalized(base, local)), json.valueToTree(local), json.valueToTree(incoming));
        // 只有原草稿没有的分录才可另配表名。若本地已删、上游又修改，则是否恢复随该项冲突决定。
        for (var section : incoming.entities().subList(1, incoming.entities().size())) {
            if (local.entities().stream().anyMatch(existing -> existing.id().equals(section.id()))) {
                continue;
            }
            String path = "entities[" + section.id() + "]";
            if (conflicts.contains(path) || changes.stream().anyMatch(change -> path.equals(change.path()) && "TEMPLATE".equals(change.action()))) {
                newTables.add(new NewTable(section.id(), section.name(), section.tableName(), conflicts.contains(path) ? path : null));
            }
        }
        return result;
    }

    BillDefinitionForm accept(JsonNode result, Map<String, String> tables) {
        check(conflicts.equals(choices.keySet()), "请逐项核对所有冲突，模板或本地草稿变化后需要重新对比");
        var names = tables == null ? Map.<String, String>of() : tables;
        var required = new HashSet<String>();
        for (var section : newTables) {
            if (section.conflictPath() == null || "TEMPLATE".equals(choices.get(section.conflictPath()))) {
                required.add(section.id());
            }
        }
        check(required.equals(names.keySet()), "请仅为本次合入的新增分录逐一指定表名");
        var merged = json.treeToValue(result, BillDefinitionForm.class);
        return names.isEmpty() ? merged : BillDefinitionCopy.rewrite(merged, merged.objectKey(), merged.name(), names, ref -> ref);
    }

    // 已存在的实体保留目标表名，新分录由副本主表名派生；原对象编码、原库表名不参与三方覆盖。
    private BillDefinitionForm normalized(BillDefinitionForm snapshot, BillDefinitionForm local) {
        Map<String, String> tables = new HashMap<>();
        for (var section : local.entities()) {
            tables.put(section.id(), section.tableName());
        }
        for (var section : snapshot.entities()) {
            String suffix = section.key().replaceAll("([A-Z])", "_$1").toLowerCase(java.util.Locale.ROOT);
            tables.putIfAbsent(section.id(), local.entities().getFirst().tableName() + "_" + suffix);
        }
        return BillDefinitionCopy.rewrite(snapshot, local.objectKey(), snapshot.name(), tables, ref -> ref);
    }

    private JsonNode merge(String path, JsonNode base, JsonNode local, JsonNode next) {
        if (base.equals(next) && local.equals(base)) {
            return local;
        }
        if (local.isObject() && next.isObject() && base.isObject()) {
            if ("layout".equals(path)) {
                var original = new Layout(base);
                var ours = new Layout(local);
                var theirs = new Layout(next);
                if (original.moved(ours) || original.moved(theirs) || ours.moved(theirs)) {
                    // 跨容器移动独立于控件属性。若两边各自合法的移动合在一起形成环或悬空节点，须整体选择布局。
                    var layout = new BillTemplateMerge(json, choices);
                    var result = layout.mergeLayout(original, ours, theirs);
                    if (result == null) {
                        return choose(path, base, local, next);
                    }
                    changes.addAll(layout.changes);
                    conflicts.addAll(layout.conflicts);
                    return result;
                }
            }
            var merged = json.createObjectNode();
            var keys = new LinkedHashSet<>(base.propertyNames());
            keys.addAll(local.propertyNames());
            keys.addAll(next.propertyNames());
            for (String key : keys) {
                var child = merge(path.isEmpty() ? key : path + "." + key, base.path(key), local.path(key), next.path(key));
                if (!child.isMissingNode()) {
                    merged.set(key, child);
                }
            }
            return merged;
        }
        // 未配置过规则或操作时基线会省略集合，首次在两侧分别新增也应按稳定标识比较。
        boolean initial = base.isMissingNode() && ("rules".equals(path) || "commands".equals(path));
        if ((initial || identified(base)) && identified(local) && identified(next)) {
            return collection(path, indexed(base), indexed(local), indexed(next));
        }
        return choose(path, base, local, next);
    }

    // 实体、字段、控件、操作、插件按稳定标识比较。无标识的列表按整体选择，防止按下标错配。
    private static boolean identified(JsonNode value) {
        if (!value.isArray()) {
            return false;
        }
        Set<String> identifiers = new HashSet<>();
        for (var child : value) {
            if (!child.hasNonNull("id") || !identifiers.add(child.path("id").asString())) {
                return false;
            }
        }
        return true;
    }

    private static Map<String, JsonNode> indexed(JsonNode value) {
        Map<String, JsonNode> result = new LinkedHashMap<>();
        for (var child : value) {
            result.put(child.path("id").asString(), child);
        }
        return result;
    }

    private JsonNode collection(String path, Map<String, JsonNode> base, Map<String, JsonNode> local, Map<String, JsonNode> next) {
        var values = mergeItems(path, base, local, next);
        var result = json.createArrayNode();
        order(path, base.keySet(), local.keySet(), next.keySet(), values.keySet()).forEach(id -> result.add(values.get(id)));
        return result;
    }

    private Map<String, JsonNode> mergeItems(String path, Map<String, JsonNode> base, Map<String, JsonNode> local, Map<String, JsonNode> next) {
        var all = new LinkedHashSet<>(base.keySet());
        all.addAll(local.keySet());
        all.addAll(next.keySet());
        var absent = MissingNode.getInstance();
        Map<String, JsonNode> values = new LinkedHashMap<>();
        for (String id : all) {
            var child = merge(path + "[" + id + "]", base.getOrDefault(id, absent), local.getOrDefault(id, absent), next.getOrDefault(id, absent));
            if (!child.isMissingNode()) {
                values.put(id, child);
            }
        }
        return values;
    }

    private List<String> order(String path, Collection<String> base, Collection<String> local, Collection<String> next, Set<String> retained) {
        var common = new HashSet<>(base);
        common.retainAll(new HashSet<>(local));
        common.retainAll(new HashSet<>(next));
        common.retainAll(retained);
        var original = base.stream().filter(common::contains).toList();
        var ours = local.stream().filter(common::contains).toList();
        var theirs = next.stream().filter(common::contains).toList();
        boolean remote = !original.equals(theirs);
        if (remote || !original.equals(ours)) {
            var selected = choose(path + ".@order", json.valueToTree(original), json.valueToTree(ours), json.valueToTree(theirs));
            remote = selected.equals(json.valueToTree(theirs));
        }
        // 保留选定一侧的顺序，另一侧新增的元素放回各自前驱之后，避免因插入字段造成全表冲突。
        var primary = remote ? next : local;
        var present = new HashSet<>(primary);
        Map<String, List<String>> additions = new HashMap<>();
        String previous = null;
        for (String id : remote ? local : next) {
            if (!retained.contains(id)) {
                continue;
            }
            if (present.contains(id)) {
                previous = id;
            } else {
                additions.computeIfAbsent(previous, ignored -> new ArrayList<>()).add(id);
            }
        }
        var result = new ArrayList<>(additions.getOrDefault(null, List.of()));
        for (String id : primary) {
            if (retained.contains(id)) {
                result.add(id);
                result.addAll(additions.getOrDefault(id, List.of()));
            }
        }
        return result;
    }

    /** 将控件的归属与兄弟顺序分开，使同一控件移出原面板后仍可按标识合并。 */
    private static final class Layout {
        private final String root;
        private final Map<String, JsonNode> controls = new LinkedHashMap<>();
        private final Map<String, List<String>> children = new HashMap<>();

        Layout(JsonNode layout) {
            root = collect((ObjectNode) layout.deepCopy(), null);
        }

        private String collect(ObjectNode control, String parent) {
            String id = control.path("id").asString();
            controls.put(id, control);
            if (parent != null) {
                control.put("@parent", parent);
            }
            var nodes = control.path("children");
            if (nodes.isArray()) {
                control.remove("children");
                var order = new ArrayList<String>();
                children.put(id, order);
                for (var child : nodes) {
                    order.add(collect((ObjectNode) child, id));
                }
            }
            return id;
        }

        boolean moved(Layout other) {
            return controls.entrySet().stream().anyMatch(entry -> other.controls.containsKey(entry.getKey())
                    && !entry.getValue().path("@parent").equals(other.controls.get(entry.getKey()).path("@parent")));
        }

        String label(String id) {
            var control = controls.get(id);
            return control != null && control.hasNonNull("title") && !control.path("title").asString().isBlank()
                    ? control.path("title").asString() + "（" + id + "）"
                    : id;
        }
    }

    private JsonNode mergeLayout(Layout base, Layout local, Layout next) {
        if (!base.root.equals(local.root) || !base.root.equals(next.root)) {
            return null;
        }
        var controls = mergeItems("layout.children", base.controls, local.controls, next.controls);
        // 使用各版本自己的容器标题，既能识别新容器，也能区分同名面板。合并时始终使用原标识。
        changes.replaceAll(change -> change.path().endsWith(".@parent")
                ? new Change(change.path(), base.label(change.base()), local.label(change.local()), next.label(change.incoming()), change.action())
                : change);
        Map<String, Set<String>> children = new HashMap<>();
        controls.forEach((id, node) -> {
            if (node.has("@parent")) {
                children.computeIfAbsent(node.path("@parent").asString(), ignored -> new HashSet<>()).add(id);
                ((ObjectNode) node).remove("@parent");
            }
        });
        var pending = new ArrayDeque<String>();
        pending.add(base.root);
        int visited = 0;
        while (!pending.isEmpty()) {
            String id = pending.removeFirst();
            visited++;
            if (!base.children.containsKey(id) && !local.children.containsKey(id) && !next.children.containsKey(id)) {
                continue;
            }
            var array = ((ObjectNode) controls.get(id)).putArray("children");
            var siblings = order("layout.children[" + id + "].children", base.children.getOrDefault(id, List.of()),
                    local.children.getOrDefault(id, List.of()), next.children.getOrDefault(id, List.of()), children.getOrDefault(id, Set.of()));
            for (String child : siblings) {
                array.add(controls.get(child));
                pending.addLast(child);
            }
        }
        // 每个非根控件只有一个父节点，未能从根遍历到的控件必定失去父节点或相互形成环。
        return visited == controls.size() ? controls.get(base.root) : null;
    }

    private JsonNode choose(String path, JsonNode base, JsonNode local, JsonNode next) {
        String action;
        if (local.equals(next)) {
            action = "SAME";
        } else if (base.equals(next)) {
            action = "LOCAL";
        } else if (base.equals(local)) {
            action = "TEMPLATE";
        } else {
            action = "CONFLICT";
            conflicts.add(path);
        }
        changes.add(new Change(path, display(base), display(local), display(next), action));
        if ("CONFLICT".equals(action)) {
            action = choices.getOrDefault(path, "LOCAL");
            check("LOCAL".equals(action) || "TEMPLATE".equals(action), "冲突处理选项无效");
        }
        return "TEMPLATE".equals(action) ? next : local;
    }

    private static String display(JsonNode node) {
        if (node.isMissingNode()) {
            return "（不存在）";
        }
        return node.isString() ? node.asString() : node.toString();
    }
}
