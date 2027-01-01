package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;

import sm.domain.sys.development.appworkspace.model.vo.WorkspaceComparisonVO.Relation;
import sm.domain.sys.development.appworkspace.service.WorkspaceSnapshots.Document;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;

/** 依赖方向为消费方指向提供方。反向影响按已发布消费者计算，结论来自显式契约，不推测脚本行为。 */
final class WorkspaceImpact {
    private record Identity(String kind, String key) {
    }

    private record Edge(Document consumer, Identity provider, String version, String location, Map<String, String> properties) {
    }

    private record Revision(Identity key, String version) {
    }

    private record Route(Revision node, List<Identity> path) {
    }

    private final Map<Identity, Document> published = new HashMap<>();
    private final Map<Identity, List<Edge>> consumers = new HashMap<>();

    WorkspaceImpact(List<Document> documents) {
        include(documents);
    }

    void include(List<Document> documents) {
        for (var item : documents) {
            // 早期审批版本只补充反向使用位置，不能替代当前发布版。
            if (!item.earlierApproval()) {
                published.put(identity(item), item);
            }
            for (var edge : edges(item)) {
                consumers.computeIfAbsent(edge.provider(), ignored -> new ArrayList<>()).add(edge);
            }
        }
    }

    // 单据引用和转换可以跨应用；流程和方案归属其业务应用。只补读实际可达应用的流程与归档。
    Set<String> affectedApplications(Document selected) {
        var applications = new HashSet<String>();
        applications.add(selected.resource().application());
        var pending = new ArrayDeque<Identity>();
        var visited = new HashSet<Identity>();
        pending.add(identity(selected));
        while (!pending.isEmpty()) {
            var provider = pending.removeFirst();
            if (visited.add(provider)) {
                for (var edge : consumers.getOrDefault(provider, List.of())) {
                    applications.add(edge.consumer().resource().application());
                    pending.add(identity(edge.consumer()));
                }
            }
        }
        return applications;
    }

    List<Relation> inspect(Document selected) {
        var result = new ArrayList<Relation>();
        var source = identity(selected);
        for (var edge : edges(selected)) {
            var provider = published.get(edge.provider());
            var path = List.of(source.key(), provider == null ? "不可用" : edge.provider().key());
            result.add(relation(edge, false, path, provider, provider));
        }
        // 每个节点只展开一次，保留同一字段的多个直接使用位置。引用环不会触发递归。
        var pending = new ArrayDeque<Route>();
        var root = new Revision(source, selected.version());
        pending.add(new Route(root, List.of(source)));
        var visited = new HashSet<Revision>();
        visited.add(root);
        while (!pending.isEmpty()) {
            var current = pending.removeFirst();
            var key = current.node().key();
            for (var edge : consumers.getOrDefault(key, List.of())) {
                // 经过冻结的流程版本向上跟踪时，不能把选择其他流程版本的方案也接到该路径上。
                if (!key.equals(source) && "FLOW".equals(key.kind()) && edge.version() != null && !edge.version().equals(current.node().version())) {
                    continue;
                }
                var consumer = identity(edge.consumer());
                if (current.path().contains(consumer)) {
                    continue;
                }
                var path = new ArrayList<>(current.path());
                path.add(consumer);
                result.add(relation(edge, true, path.stream().map(Identity::key).toList(), edge.consumer(),
                        key.equals(source) ? selected : published.get(key)));
                var next = new Revision(consumer, edge.consumer().version());
                if (visited.add(next)) {
                    pending.add(new Route(next, path));
                }
            }
        }
        return result;
    }

    private static Relation relation(Edge edge, boolean reverse, List<String> path, Document target, Document provider) {
        String severity = "提示";
        String reason = reverse ? "直接引用所选资源" : "依赖已登记";
        if (target == null) {
            severity = "复核";
            reason = "尚未发布、不可用或没有详情权限";
        } else if (path.size() > 2) {
            severity = "复核";
            reason = "间接影响，按绑定版本核对";
        } else {
            var invalid = incompatible(edge, provider);
            String version = WorkspaceSnapshots.DRAFT.equals(provider.version()) ? provider.resource().publishedVersion() : provider.version();
            if (!invalid.isEmpty()) {
                severity = "阻断";
                reason = "公开属性缺失或类型不匹配：" + String.join("、", invalid);
            } else if (!matchesVersion(edge, provider, version)) {
                severity = "复核";
                reason = "有明确的版本绑定，不会自动换版";
            }
        }
        return new Relation(reverse, path, target == null ? null : target.resource(), target == null ? null : target.version(),
                edge.version(), edge.location(), severity, reason);
    }

    private static boolean matchesVersion(Edge edge, Document provider, String version) {
        if (edge.version() == null || edge.version().equals(version)) {
            return true;
        }
        return version != null && "BILL".equals(edge.consumer().resource().kind())
                && BillObjectRef.acceptsVersion("CODE".equals(provider.resource().status()), Integer.parseInt(version), Integer.parseInt(edge.version()));
    }

    private static List<String> incompatible(Edge edge, Document provider) {
        var invalid = new ArrayList<String>();
        if (!edge.properties().isEmpty()) {
            var types = new HashMap<String, String>();
            var allowed = new HashSet<String>();
            for (var field : fields(provider.body())) {
                String id = field.path("id").asString("");
                types.put(id, field.path("type").asString(""));
                if ("name".equals(field.path("key").asString(""))) {
                    allowed.add(id);
                }
            }
            for (var property : provider.body().path("masterData").path("lookupFields")) {
                allowed.add(property.asString());
            }
            for (var property : edge.properties().entrySet()) {
                String id = property.getKey().substring("field:".length());
                if (!property.getValue().equals(types.get(id)) || provider.body().hasNonNull("masterData") && !allowed.contains(id)) {
                    invalid.add(property.getKey());
                }
            }
        }
        return invalid;
    }

    private static Identity identity(Document document) {
        return new Identity(document.resource().kind(), document.resource().number());
    }

    private static List<Edge> edges(Document document) {
        var edges = new ArrayList<Edge>();
        var body = document.body();
        switch (document.resource().kind()) {
            case "BILL" -> references(document, edges);
            case "REPORT" -> {
                Map<String, String> fields = body.hasNonNull("fieldId") ? Map.of("field:" + body.path("fieldId").asString(), body.path("fieldType").asString()) : Map.of();
                edges.add(new Edge(document, new Identity("BILL", body.path("objectKey").asString()), body.path("sourceVersion").asString(), "报表统计来源", fields));
            }
            case "RULE" -> {
                for (var role : List.of("source", "target")) {
                    var endpoint = body.path(role);
                    if (endpoint.hasNonNull("objectKey")) {
                        edges.add(new Edge(document, new Identity("BILL", endpoint.get("objectKey").asString()), endpoint.path("version").asString(null),
                                role.equals("source") ? "转换源单" : "转换目标单", Map.of()));
                    }
                }
            }
            case "FLOW" -> {
                String object = body.path("objectKey").asString();
                String context = document.earlierApproval() ? "启用中的历史审批版本 · " : "";
                edges.add(new Edge(document, new Identity("BILL", object), body.path("businessRevision").asString(null), context + "流程适用对象", Map.of()));
                String prefix = object + ":";
                for (var node : body.path("nodes")) {
                    String service = node.path("service").asString("");
                    if (service.startsWith(prefix)) {
                        edges.add(new Edge(document, new Identity("RULE", service.substring(prefix.length())), node.path("serviceRevision").asString(null),
                                context + "服务节点 · " + node.path("name").asString("") + " [" + node.path("id").asString("") + "]", Map.of()));
                    }
                }
            }
            case "SOLUTION" -> {
                for (var member : body.path("members")) {
                    // 首页只随应用目录交付，不是可独立定位的工作台资源。引用报表已作为方案成员进入依赖图。
                    if ("HOME".equals(member.path("kind").asString())) {
                        continue;
                    }
                    edges.add(new Edge(document, new Identity(member.path("kind").asString(), member.path("key").asString()), member.path("version").asString(null), "方案成员", Map.of()));
                }
            }
            default -> throw new IllegalStateException("未知工作台资源");
        }
        return edges;
    }

    private static void references(Document document, List<Edge> edges) {
        var fields = fields(document.body());
        var defaults = new HashMap<String, List<String>>();
        for (var field : fields) {
            var rules = field.path("rules");
            if (rules.hasNonNull("defaultFieldId") && rules.hasNonNull("referenceProperty")) {
                defaults.computeIfAbsent(rules.get("defaultFieldId").asString(), ignored -> new ArrayList<>()).add(field.path("name").asString() + " 默认值");
            }
        }
        for (var field : fields) {
            var reference = field.path("objectRef");
            if (!reference.hasNonNull("objectKey")) {
                continue;
            }
            var properties = new LinkedHashMap<String, String>();
            if (reference.hasNonNull("nameFieldId")) {
                properties.put("field:" + reference.get("nameFieldId").asString(), "TEXT");
            }
            for (var property : reference.path("properties")) {
                String id = property.path("id").asString("");
                if (id.startsWith("field:")) {
                    properties.put(id, property.path("type").asString(""));
                }
            }
            String id = field.path("id").asString("");
            var usages = new ArrayList<String>();
            usages.add(field.path("name").asString("") + " [" + id + "]");
            usages.addAll(properties.keySet());
            usages.addAll(defaults.getOrDefault(id, List.of()));
            edges.add(new Edge(document, new Identity("BILL", reference.get("objectKey").asString()), reference.path("version").asString(null), String.join(" · ", usages), properties));
        }
    }

    static List<JsonNode> fields(JsonNode body) {
        var result = new ArrayList<JsonNode>();
        body.path("fields").forEach(result::add);
        for (String collection : List.of("entities", "entries")) {
            for (var entity : body.path(collection)) {
                entity.path("fields").forEach(result::add);
            }
        }
        return result;
    }
}
