package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;

import sm.domain.sys.development.appworkspace.model.vo.WorkspaceComparisonVO.Change;
import sm.domain.sys.development.appworkspace.service.WorkspaceSnapshots.Document;

/** 使用领域内稳定标识对齐属性。顺序独立比较，避免前插一行把后面的所有属性都报告成修改。 */
final class WorkspaceDifference {
    private static final Set<String> UNORDERED = Set.of("members", "operations", "lookupFields", "properties");
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, List<String>> orders = new LinkedHashMap<>();

    private WorkspaceDifference(JsonNode definition) {
        if (definition != null) {
            collect("", definition);
        }
    }

    static List<Change> compare(Document before, Document after) {
        if (before == null) {
            return compare(null, after.body());
        }
        // 与草稿比较时，只核对设计者可保存的声明。发布时冻结的版本仍用于依赖分析及发布版之间的比较。
        if (WorkspaceSnapshots.DRAFT.equals(before.version()) || WorkspaceSnapshots.DRAFT.equals(after.version())) {
            return compare(authored(before), authored(after));
        }
        return compare(before.body(), after.body());
    }

    private static JsonNode authored(Document document) {
        return switch (document.resource().kind()) {
            case "SOLUTION" -> selection(document.body());
            case "FLOW" -> {
                var model = document.body().deepCopy().asObject();
                model.remove("businessRevision");
                for (var node : model.path("nodes")) {
                    node.asObject().remove("serviceRevision");
                }
                yield model;
            }
            default -> document.body();
        };
    }

    private static JsonNode selection(JsonNode manifest) {
        var result = manifest.deepCopy().asObject().retain("number", "name", "application", "members");
        // 首页随目录自动纳入，草稿中的手选成员不包含它。两份发布记录互比时仍保留首页版本差异。
        var members = result.path("members").asArray();
        for (int index = members.size() - 1; index >= 0; index--) {
            var member = members.get(index);
            if ("HOME".equals(member.path("kind").asString())) {
                members.remove(index);
                continue;
            }
            if ("FLOW".equals(member.path("kind").asString())) {
                member.asObject().retain("kind", "key", "version");
            } else {
                member.asObject().retain("kind", "key");
            }
        }
        return result;
    }

    static List<Change> compare(JsonNode before, JsonNode after) {
        var base = new WorkspaceDifference(before);
        var next = new WorkspaceDifference(after);
        var changes = new ArrayList<Change>();
        var paths = new LinkedHashSet<>(base.values.keySet());
        paths.addAll(next.values.keySet());
        for (String path : paths) {
            String previous = base.values.get(path);
            String current = next.values.get(path);
            if (!java.util.Objects.equals(previous, current)) {
                boolean moved = path.endsWith("/所属容器") || path.startsWith("directory/menus/") && path.endsWith("/parent");
                String type = previous == null ? "新增" : current == null ? "删除" : moved ? "移动" : "修改";
                changes.add(new Change(type, section(path), path, display(previous), display(current)));
            }
        }
        for (var group : base.orders.entrySet()) {
            String path = group.getKey();
            var prior = group.getValue();
            var current = next.orders.get(path);
            if (current == null || prior.equals(current)) {
                continue;
            }
            var retained = new LinkedHashSet<>(prior);
            retained.retainAll(new LinkedHashSet<>(current));
            var oldOrder = prior.stream().filter(retained::contains).toList();
            var newOrder = current.stream().filter(retained::contains).toList();
            if (!oldOrder.equals(newOrder)) {
                changes.add(new Change("移动", section(path), path + "/顺序", display(String.join(" → ", oldOrder)), display(String.join(" → ", newOrder))));
            }
        }
        return changes;
    }

    private void collect(String path, JsonNode value) {
        if (value.isArray()) {
            sequence(path, value);
        } else if (value.isObject()) {
            for (String key : value.propertyNames()) {
                if (value.hasNonNull(key)) {
                    collect(path.isEmpty() ? escape(key) : path + "/" + escape(key), value.get(key));
                }
            }
        } else {
            values.put(path, value.toString());
        }
    }

    private void sequence(String path, JsonNode array) {
        String field = path.substring(path.lastIndexOf('/') + 1);
        var order = new ArrayList<String>();
        var counts = new HashMap<String, Integer>();
        for (var item : array) {
            String key = identity(field, item);
            if (key != null) {
                counts.merge(key, 1, Integer::sum);
            }
        }
        int index = 0;
        for (var item : array) {
            index++;
            String key = identity(field, item);
            if (key == null || counts.get(key) > 1) {
                // 没有唯一标识的表达式按位置呈现，不伪造跨位置的绑定关系。
                collect(path + "/第" + index + "项", item);
                continue;
            }
            String itemPath = path + "/[" + escape(key) + "]";
            if (path.startsWith("layout/") && "children".equals(field)) {
                // 容器切换不改变控件身份，不把整个控件报告为删除后重建。
                itemPath = "layout/控件[" + escape(key) + "]";
                values.put(itemPath + "/所属容器", path.substring(0, path.lastIndexOf('/')));
            }
            if ("directory/menus".equals(path) && !item.hasNonNull("parent")) {
                // 根级也是菜单的位置，跨越根级和分组时保留同一条移动记录。
                values.put(itemPath + "/parent", "应用根级");
            }
            collect(itemPath, item);
            order.add(key);
        }
        if (!UNORDERED.contains(field)) {
            orders.put(path, order);
        }
    }

    private static String identity(String field, JsonNode item) {
        if (item.isString()) {
            return item.asString();
        }
        if ("members".equals(field)) {
            return item.path("kind").asString("") + ":" + item.path("key").asString("");
        }
        if ("mappings".equals(field)) {
            var target = item.path("target");
            return target.path("scope").asString("") + ":" + target.path("fieldId").asString("");
        }
        for (String property : List.of("id", "key", "number", "path", "targetEntryId", "sourceFieldId")) {
            if (item.path(property).isString()) {
                return item.get(property).asString();
            }
        }
        return null;
    }

    private static String escape(String name) {
        return name.replace("~", "~0").replace("/", "~1");
    }

    private static String display(String text) {
        return text == null || text.length() <= 400 ? text : text.substring(0, 400) + "…";
    }

    private static String section(String path) {
        return switch (path.split("/", 2)[0]) {
            case "entities" -> "实体字段";
            case "numbering" -> "编号规则";
            case "attachments" -> "附件策略";
            case "dataPolicy" -> "数据范围";
            case "rules" -> "业务规则";
            case "commands" -> "业务操作";
            case "sourceLockedFields" -> "下推字段保护";
            case "masterData" -> "基础资料";
            case "layout" -> "编辑界面";
            case "listFields", "listView" -> "列表界面";
            case "operations", "workflowEnabled" -> "业务操作";
            case "plugins" -> "插件绑定";
            case "source", "target", "condition", "mappings", "entries", "bizDate", "writebacks", "allowRepeat" -> "转换规则";
            case "nodes" -> "流程节点";
            case "members" -> "方案成员";
            case "directory" -> "应用目录";
            default -> "基本信息";
        };
    }
}
