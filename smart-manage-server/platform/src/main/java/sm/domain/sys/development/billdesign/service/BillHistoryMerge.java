package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO.Change;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 在草稿副本上逐项采用显示属性。路径只用于匹配服务端生成的选项，不作为客户端可写的 JSON 指针。 */
final class BillHistoryMerge {
    private final JsonMapper json;
    private final Set<String> selected;
    private final List<Change> changes = new ArrayList<>();

    BillHistoryMerge(JsonMapper json, List<String> paths) {
        this.json = json;
        selected = new HashSet<>(paths);
        check(selected.size() == paths.size(), "不能重复选择同一历史属性");
    }

    List<Change> changes() {
        return List.copyOf(changes);
    }

    BillDefinitionForm compare(BillDefinitionForm installed, BillDefinitionForm draft, BillDefinitionForm history) {
        check(installed.objectKey().equals(draft.objectKey()) && installed.objectKey().equals(history.objectKey())
                && installed.objectKind().equals(history.objectKind()) && installed.objectKind().equals(draft.objectKind()), "历史版本和草稿不属于同一设计对象");
        var base = json.valueToTree(installed).asObject();
        var local = json.valueToTree(draft).asObject();
        var incoming = json.valueToTree(history).asObject();
        properties("", "对象", base, local, incoming, "name");
        var labels = new LinkedHashMap<String, String>();
        for (var entity : draft.entities()) {
            labels.put(entity.id(), entity.name());
            entity.fields().forEach(field -> labels.put(field.id(), field.name()));
        }
        match(base.path("entities"), local.path("entities"), incoming.path("entities"), (id, original, ours, theirs) -> {
            if (sameBinding(original, ours, theirs, "key")) {
                String prefix = "entities[" + id + "].";
                properties(prefix, "实体 " + labels.get(id), original, ours, theirs, "name");
                match(original.path("fields"), ours.path("fields"), theirs.path("fields"), (field, prev, current, old) -> {
                    if (sameBinding(prev, current, old, "key", "type")) {
                        properties(prefix + "fields[" + field + "].", "字段 " + labels.get(field), prev, current, old, "name");
                    }
                });
            }
        });
        form(base.path("layout"), local, incoming.path("layout"), labels);
        list(base, local, incoming, labels);
        check(selected.isEmpty(), "所选项不属于可采用的历史显示属性，请重新对照");
        if (changes.isEmpty()) {
            return draft;
        }
        return json.treeToValue(local, BillDefinitionForm.class);
    }

    private void form(JsonNode original, ObjectNode draft, JsonNode history, Map<String, String> labels) {
        var base = new BillLayoutTree(original);
        var local = new BillLayoutTree(draft.path("layout"));
        var incoming = new BillLayoutTree(history);
        // 控件即使移入其他面板也按标识匹配。已删除的字段、变更过绑定的控件都不能从旧版本重新带回。
        local.controls.forEach((id, node) -> {
            var before = base.controls.get(id);
            var after = incoming.controls.get(id);
            if (!sameBinding(before, node, after, "type", "fieldId", "entityId")) {
                return;
            }
            var current = (ObjectNode) node;
            String path = "layout[" + id + "].";
            String label = labels.getOrDefault(current.path("fieldId").asString(""), local.label(id));
            properties(path, label, before, current, after, "title", "direction", "wrap", "gap", "grow", "justify", "align",
                    "maxColumns", "columnSpan", "fullWidth", "multiline", "placeholder", "width", "fontSize", "bold", "color",
                    "collapsible", "defaultCollapsed", "valueColor", "valueBackground", "valueAlign", "valueFontSize");
            // 输入步长影响录入行为，保留本地值。首次配置或清空可选样式时也逐项比较。
            var style = current.path("input").isObject() ? (ObjectNode) current.path("input") : json.createObjectNode();
            properties(path + "input.", label, before.path("input"), style, after.path("input"),
                    "help", "prefix", "suffix", "rows", "autoSize", "showCount", "groupDigits", "presentation");
            if (!style.isEmpty()) {
                current.set("input", style);
            }
            String parent = after.path("@parent").asString("");
            if (before.has("@parent") && current.has("@parent") && local.children.containsKey(parent)
                    && sameBinding(base.controls.get(parent), local.controls.get(parent), incoming.controls.get(parent), "type", "entityId")) {
                properties(path, label, before, current, after, "@parent");
            }
        });
        // 选择器始终以稳定标识比对。界面展示对应面板标题和字段名称，避免让开发者从自动生成的控件标识猜测位置。
        changes.replaceAll(change -> change.path().endsWith(".@parent")
                ? new Change(change.path(), change.label(), base.label(change.base()), local.label(change.local()), incoming.label(change.incoming()), change.action())
                : change);
        var captions = new LinkedHashMap<String, String>();
        local.controls.forEach((id, control) -> captions.put(id, labels.getOrDefault(control.path("fieldId").asString(""), local.label(id))));
        var rebuilt = BillLayoutTree.rebuild(base, local, incoming, local.controls,
                (path, previous, ours, theirs, retained) -> order(path, previous, ours, theirs, retained, captions));
        check(rebuilt != null, "所选容器移动会形成循环或丢失控件，请调整选择");
        draft.set("layout", rebuilt);
    }

    private void list(ObjectNode base, ObjectNode local, ObjectNode incoming, Map<String, String> labels) {
        // 旧版简单列表只使用单头字段标识。保留草稿的列集合，不能通过顺序变化增加可见字段。
        var fields = strings(local.path("listFields"));
        var ordered = order("listFields", strings(base.path("listFields")), fields, strings(incoming.path("listFields")), new HashSet<>(fields), labels);
        local.set("listFields", json.valueToTree(ordered));
        var before = base.path("listView").path("columns");
        var current = local.path("listView").path("columns");
        var after = incoming.path("listView").path("columns");
        if (!before.isArray() || !current.isArray() || !after.isArray()) {
            return;
        }
        match(before, current, after, (id, original, ours, theirs) -> {
            if (sameBinding(original, ours, theirs, "path", "aggregate")) {
                String label = ours.path("title").asString(ours.path("path").asString());
                properties("listView.columns[" + id + "].", "列表列 " + label, original, ours, theirs, "title", "width", "fixed", "align", "format");
            }
        });
        var columns = index(current);
        var captions = new LinkedHashMap<String, String>();
        columns.forEach((id, column) -> {
            String path = column.path("path").asString();
            captions.put(id, column.path("title").asString(labels.getOrDefault(path, path)));
        });
        var ids = order("listView.columns", index(before).keySet(), columns.keySet(), index(after).keySet(), columns.keySet(), captions);
        var result = ((ObjectNode) local.path("listView")).putArray("columns");
        ids.forEach(id -> result.add(columns.get(id)));
    }

    private List<String> order(String path, Collection<String> base, Collection<String> local, Collection<String> incoming, Set<String> retained, Map<String, String> labels) {
        var common = new HashSet<>(base);
        common.retainAll(local);
        common.retainAll(incoming);
        common.retainAll(retained);
        String label = path.startsWith("layout") ? "容器内控件顺序" : "列表列顺序";
        var original = base.stream().filter(common::contains).toList();
        var ours = local.stream().filter(common::contains).toList();
        var theirs = incoming.stream().filter(common::contains).toList();
        boolean remote = select(path + ".@order", label, original, ours, theirs, ids -> sequence(ids, labels));
        return BillLayoutTree.order(local, incoming, retained, remote);
    }

    private static String sequence(List<String> ids, Map<String, String> labels) {
        return String.join(" → ", ids.stream().map(id -> labels.getOrDefault(id, id)).toList());
    }

    private void properties(String path, String label, JsonNode base, ObjectNode local, JsonNode incoming, String... keys) {
        for (String key : keys) {
            var next = incoming.get(key);
            if (select(path + key, label + " · " + title(key), value(base.get(key)), value(local.get(key)), value(next), BillHistoryMerge::display)) {
                if (next == null || next.isNull()) {
                    local.remove(key);
                } else {
                    local.set(key, next);
                }
            }
        }
    }

    private static Object value(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        return node.isBoolean() ? node.asBoolean() : node.asString();
    }

    private <T> boolean select(String path, String label, T base, T local, T incoming, Function<T, String> render) {
        if (Objects.equals(base, incoming) || Objects.equals(local, incoming)) {
            return false;
        }
        String action = Objects.equals(base, local) ? "HISTORY" : "CONFLICT";
        changes.add(new Change(path, label, render.apply(base), render.apply(local), render.apply(incoming), action));
        return selected.remove(path);
    }

    private static String display(Object value) {
        if (value instanceof Boolean flag) {
            return flag ? "是" : "否";
        }
        return value == null ? "（未设置）" : value.toString();
    }

    private static boolean sameBinding(JsonNode base, JsonNode local, JsonNode incoming, String... keys) {
        if (base == null || local == null || incoming == null) {
            return false;
        }
        for (String key : keys) {
            if (!base.path(key).equals(local.path(key)) || !base.path(key).equals(incoming.path(key))) {
                return false;
            }
        }
        return true;
    }

    private interface Matches {
        void accept(String id, ObjectNode base, ObjectNode local, ObjectNode incoming);
    }

    private static void match(JsonNode before, JsonNode current, JsonNode after, Matches matches) {
        var base = index(before);
        var incoming = index(after);
        index(current).forEach((id, node) -> {
            if (base.containsKey(id) && incoming.containsKey(id)) {
                matches.accept(id, base.get(id), node, incoming.get(id));
            }
        });
    }

    private static Map<String, ObjectNode> index(JsonNode nodes) {
        var result = new LinkedHashMap<String, ObjectNode>();
        nodes.forEach(node -> result.put(node.path("id").asString(), (ObjectNode) node));
        return result;
    }

    private static List<String> strings(JsonNode values) {
        var result = new ArrayList<String>();
        values.forEach(value -> result.add(value.asString()));
        return result;
    }

    private static String title(String key) {
        return switch (key) {
            case "name" -> "名称";
            case "title" -> "标题";
            case "direction" -> "方向";
            case "wrap" -> "换行";
            case "gap" -> "间距";
            case "grow" -> "伸展权重";
            case "justify" -> "主轴排列";
            case "align" -> "对齐方式";
            case "maxColumns" -> "最大列数";
            case "columnSpan" -> "跨列数";
            case "fullWidth" -> "占整行";
            case "multiline" -> "多行文本";
            case "placeholder" -> "输入提示";
            case "width" -> "宽度";
            case "fontSize" -> "字号";
            case "bold" -> "加粗";
            case "color" -> "文字颜色";
            case "collapsible" -> "允许折叠";
            case "defaultCollapsed" -> "默认收起";
            case "valueColor" -> "值文字颜色";
            case "valueBackground" -> "值背景颜色";
            case "valueAlign" -> "值对齐方式";
            case "valueFontSize" -> "值字号";
            case "help" -> "帮助信息";
            case "prefix" -> "前缀";
            case "suffix" -> "后缀";
            case "rows" -> "行数";
            case "autoSize" -> "自动高度";
            case "showCount" -> "字符计数";
            case "groupDigits" -> "千分位";
            case "presentation" -> "输入样式";
            case "fixed" -> "固定位置";
            case "format" -> "显示格式";
            case "@parent" -> "所属容器";
            default -> throw new IllegalArgumentException("未知显示属性");
        };
    }
}
