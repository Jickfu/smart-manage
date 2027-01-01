package sm.domain.sys.development.billdesign.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** 将控件的归属与兄弟顺序分开，使同一控件移出原面板后仍可按标识合并。 */
final class BillLayoutTree {
    final String root;
    final Map<String, JsonNode> controls = new LinkedHashMap<>();
    final Map<String, List<String>> children = new HashMap<>();

    BillLayoutTree(JsonNode layout) {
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

    boolean moved(BillLayoutTree other) {
        return controls.entrySet().stream().anyMatch(entry -> other.controls.containsKey(entry.getKey())
                && !entry.getValue().path("@parent").equals(other.controls.get(entry.getKey()).path("@parent")));
    }

    String label(String id) {
        var control = controls.get(id);
        return control != null && control.hasNonNull("title") && !control.path("title").asString().isBlank()
                ? control.path("title").asString() + "（" + id + "）"
                : id;
    }

    interface OrderSelector {
        List<String> select(String path, Collection<String> base, Collection<String> local, Collection<String> next, Set<String> retained);
    }

    static List<String> order(Collection<String> local, Collection<String> next, Set<String> retained, boolean remote) {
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

    static JsonNode rebuild(BillLayoutTree base, BillLayoutTree local, BillLayoutTree next, Map<String, JsonNode> controls, OrderSelector selector) {
        Map<String, Set<String>> children = new HashMap<>();
        controls.forEach((id, node) -> {
            if (node.has("@parent")) {
                children.computeIfAbsent(node.path("@parent").asString(), ignored -> new HashSet<>()).add(id);
                ((ObjectNode) node).remove("@parent");
            }
        });
        var pending = new ArrayDeque<String>();
        pending.add(local.root);
        int visited = 0;
        while (!pending.isEmpty()) {
            String id = pending.removeFirst();
            visited++;
            if (!base.children.containsKey(id) && !local.children.containsKey(id) && !next.children.containsKey(id)) {
                continue;
            }
            var array = ((ObjectNode) controls.get(id)).putArray("children");
            var siblings = selector.select("layout.children[" + id + "].children", base.children.getOrDefault(id, List.of()),
                    local.children.getOrDefault(id, List.of()), next.children.getOrDefault(id, List.of()), children.getOrDefault(id, Set.of()));
            for (String child : siblings) {
                array.add(controls.get(child));
                pending.addLast(child);
            }
        }
        // 每个非根控件只有一个父节点，未能从根遍历到的控件必定失去父节点或相互形成环。
        return visited == controls.size() ? controls.get(local.root) : null;
    }
}
