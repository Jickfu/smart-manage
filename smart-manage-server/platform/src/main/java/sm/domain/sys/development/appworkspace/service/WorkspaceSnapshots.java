package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.contract.SolutionSnapshots;
import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 按真实发布号取不可变定义。不同来源的快照在这里投影为可比较结构，不向浏览器返回原文。 */
@Component
class WorkspaceSnapshots {
    static final String DRAFT = "DRAFT";
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final WorkspaceAccess access;
    private final WorkspaceDirectory directory;
    private final SolutionSnapshots solutions;
    private final BillObjectCatalogService objects;

    WorkspaceSnapshots(JdbcTemplate jdbc, JsonMapper json, WorkspaceAccess access, WorkspaceDirectory directory, SolutionSnapshots solutions, BillObjectCatalogService objects) {
        this.jdbc = JdbcClient.create(jdbc);
        this.json = json;
        this.access = access;
        this.directory = directory;
        this.solutions = solutions;
        this.objects = objects;
    }

    record Document(WorkspaceResourceVO resource, String version, JsonNode body, boolean earlierApproval, RuleFields ruleFields) {
        Document(WorkspaceResourceVO resource, String version, JsonNode body) {
            this(resource, version, body, false);
        }

        Document(WorkspaceResourceVO resource, String version, JsonNode body, boolean earlierApproval) {
            this(resource, version, body, earlierApproval, null);
        }
    }

    /** 归档的字段契约只用于核对插件绑定，不参与规则差异或反向依赖。 */
    record RuleFields(List<ConversionPlugin.Field> source, List<ConversionPlugin.Field> target) {
        private static List<ConversionPlugin.Field> fields(JsonNode fields) {
            var result = new ArrayList<ConversionPlugin.Field>();
            for (var field : fields) {
                result.add(new ConversionPlugin.Field(field.path("id").asString(""), field.path("type").asString(""),
                        field.hasNonNull("target"), field.path("writable").asBoolean(false)));
            }
            return List.copyOf(result);
        }

        static RuleFields read(JsonNode snapshot) {
            return new RuleFields(fields(snapshot.path("source").path("fields")), fields(snapshot.path("target").path("fields")));
        }
    }

    private enum View {
        IMPACT, DRAFT_BINDINGS, RELEASE_BINDINGS
    }

    List<String> versions(WorkspaceResourceVO source, BillHistoryVO history) {
        if ("CODE".equals(source.status())) {
            return List.of(source.publishedVersion());
        }
        var result = new ArrayList<String>();
        result.add(DRAFT);
        if (history != null) {
            history.releases().forEach(entry -> result.add(Integer.toString(entry.publishedVersion())));
        } else if ("FLOW".equals(source.kind())) {
            for (int version : access.flows().versions(source.application(), source.resourceId())) {
                result.add(Integer.toString(version));
            }
        } else {
            String sql = switch (source.kind()) {
                case "RULE" -> "SELECT published_version FROM t_sys_bill_conversion_release WHERE rule_id=:id ORDER BY published_version DESC";
                case "REPORT" -> "SELECT published_version FROM t_sys_report_version WHERE report_id=:id ORDER BY published_version DESC";
                case "SOLUTION" -> "SELECT release FROM t_sys_app_solution_release WHERE solution_id=:id ORDER BY create_time DESC,id DESC";
                default -> throw unavailable();
            };
            result.addAll(jdbc.sql(sql).param("id", Long.valueOf(source.resourceId())).query(String.class).list());
        }
        return List.copyOf(result);
    }

    Document load(WorkspaceResourceVO source, String version) {
        boolean draft = DRAFT.equals(version);
        if ("CODE".equals(source.status())) {
            return new Document(source, version, json.valueToTree(objects.describe(source.number())));
        }
        if ("FLOW".equals(source.kind())) {
            var records = access.flows().snapshots(Set.of(source.application()), draft, source.resourceId(), draft ? null : Integer.valueOf(version));
            if (records.size() != 1) {
                throw unavailable();
            }
            return flow(records.getFirst(), false);
        }
        long id = Long.parseLong(source.resourceId());
        if ("REPORT".equals(source.kind())) {
            var query = draft
                    ? jdbc.sql("SELECT draft FROM t_sys_report WHERE id=:id")
                    : jdbc.sql("SELECT definition FROM t_sys_report_version WHERE report_id=:id AND published_version=:version").param("version", Integer.valueOf(version));
            var text = query.param("id", id).query(String.class).optional().orElseThrow(WorkspaceSnapshots::unavailable);
            return new Document(source, version, json.readTree(text));
        }
        if ("SOLUTION".equals(source.kind())) {
            if (!draft) {
                return new Document(source, version, solutions.release(id, version));
            }
            String members = jdbc.sql("SELECT members FROM t_sys_app_solution WHERE id=:id AND application=:app")
                    .param("id", id).param("app", source.application()).query(String.class).optional().orElseThrow(WorkspaceSnapshots::unavailable);
            var manifest = json.createObjectNode().put("number", source.number()).put("name", source.name()).put("application", source.application());
            var items = manifest.putArray("members");
            var selection = json.readTree(members);
            for (var category : List.of("bills", "rules", "flows", "reports")) {
                for (var member : selection.path(category)) {
                    var item = items.addObject();
                    if (category.equals("flows")) {
                        item.put("kind", "FLOW").put("key", member.path("key").asString()).put("version", member.path("version").asInt());
                    } else {
                        String kind = switch (category) {
                            case "bills" -> "BILL";
                            case "reports" -> "REPORT";
                            default -> "RULE";
                        };
                        item.put("kind", kind).put("key", member.asString());
                    }
                }
            }
            return new Document(source, version, manifest);
        }
        boolean bill = "BILL".equals(source.kind());
        String sql = draft
                ? (bill ? "SELECT draft,name FROM t_sys_bill_design WHERE id=:id" : "SELECT draft,name FROM t_sys_bill_conversion WHERE id=:id")
                : (bill
                        ? "SELECT definition,name FROM t_sys_bill_release WHERE design_id=:id AND published_version=:version"
                        : "SELECT definition,name FROM t_sys_bill_conversion_release WHERE rule_id=:id AND published_version=:version");
        var query = jdbc.sql(sql).param("id", id);
        if (!draft) {
            query.param("version", Integer.valueOf(version));
        }
        return query.query((row, index) -> {
            var data = json.readTree(row.getString(1));
            if (bill) {
                return new Document(source, version, data.has("definition") ? data.get("definition") : data);
            }
            var rule = data.path("rule").asObject().put("name", row.getString(2));
            return new Document(source, version, rule, false, RuleFields.read(data));
        }).optional().orElseThrow(WorkspaceSnapshots::unavailable);
    }

    List<Document> bindings(String application, boolean draft) {
        var apps = Set.of(application);
        var documents = definitions(apps, draft ? View.DRAFT_BINDINGS : View.RELEASE_BINDINGS);
        if (access.allowed("FLOW", true)) {
            for (var snapshot : access.flows().snapshots(apps, draft, null, null)) {
                documents.add(flow(snapshot, false));
            }
        }
        return documents;
    }

    private List<Document> definitions(Set<String> apps, View view) {
        var documents = new ArrayList<Document>();
        if (access.allowed("DESIGN", true)) {
            definitions(documents, apps, true, view);
        }
        if (access.allowed("RULE", true)) {
            definitions(documents, apps, false, view);
        }
        return documents;
    }

    /** 反查只读取已发布资源，不能让未发布的草稿错误地解除已有依赖。 */
    WorkspaceImpact impact(Document selected) {
        var apps = directory.catalog().stream().map(item -> item.domain() + "." + item.app()).collect(Collectors.toSet());
        if (!apps.contains(selected.resource().application())) {
            throw unavailable();
        }
        var documents = definitions(apps, View.IMPACT);
        if (access.allowed("REPORT", true)) {
            jdbc.sql("""
                SELECT report.id,report.report_key,release.name,report.published_version,release.definition
                  FROM t_sys_report report JOIN t_sys_report_version release
                    ON release.report_id=report.id AND release.published_version=report.published_version
                 WHERE split_part(report.report_key,'.',1)||'.'||split_part(report.report_key,'.',2) IN (:apps)
                """).param("apps", apps).query(row -> {
                String key = row.getString(2);
                String version = row.getString(4);
                var item = resource(WorkspaceDirectory.owner(key), "REPORT", row.getString(1), key, row.getString(3), version, null);
                documents.add(new Document(item, version, json.readTree(row.getString(5))));
            });
        }
        if (access.allowed("CODE", true)) {
            var codes = objects.codeDefinitions(null);
            if (!codes.isEmpty()) {
                var keys = jdbc.sql("""
                    SELECT replace(feature.feature_key,'/','.') FROM t_sys_feature feature
                    JOIN t_sys_app app ON app.id=feature.app_id
                    JOIN t_sys_domain domain ON domain.id=app.domain_id
                    WHERE replace(feature.feature_key,'/','.') IN (:keys)
                      AND starts_with(feature.feature_key, domain.number || '/' || app.number || '/')
                    """).param("keys", codes.stream().map(item -> item.objectKey()).toList()).query(String.class).set();
                for (var code : codes) {
                    String owner = WorkspaceDirectory.owner(code.objectKey());
                    if (apps.contains(owner) && keys.contains(code.objectKey())) {
                        var row = resource(owner, "BILL", "CODE:" + code.objectKey(), code.objectKey(), code.name(), String.valueOf(code.version()), code.objectKind());
                        documents.add(new Document(row, row.publishedVersion(), json.valueToTree(code)));
                    }
                }
            }
        }
        var graph = new WorkspaceImpact(documents);
        var affected = graph.affectedApplications(selected);
        var consumers = new ArrayList<Document>();
        if (access.allowed("FLOW", true)) {
            var flows = access.flows();
            flows.snapshots(affected, false, null, null).forEach(snapshot -> consumers.add(flow(snapshot, false)));
            flows.earlierApprovals(affected).forEach(snapshot -> consumers.add(flow(snapshot, true)));
        }
        if (access.allowed("SOLUTION", true)) {
            for (var item : solutions.latest(affected).entrySet()) {
                var manifest = item.getValue();
                var row = resource(manifest.path("application").asString(), "SOLUTION", item.getKey().toString(), manifest.path("number").asString(), manifest.path("name").asString(), manifest.path("release").asString(), null);
                consumers.add(new Document(row, row.publishedVersion(), manifest));
            }
        }
        graph.include(consumers);
        return graph;
    }

    private void definitions(List<Document> documents, Set<String> apps, boolean bill, View view) {
        boolean draft = view == View.DRAFT_BINDINGS;
        boolean ruleBindings = !bill && view != View.IMPACT;
        String key = bill ? "a.object_key" : "a.source_key";
        String table = bill ? "t_sys_bill_design" : "t_sys_bill_conversion";
        String join = bill ? "t_sys_bill_release b ON b.design_id=a.id" : "t_sys_bill_conversion_release b ON b.rule_id=a.id";
        String content = (draft ? "a.draft" : "b.definition") + "::jsonb";
        String model = bill ? "coalesce(" + content + "->'definition'," + content + ")" : content + "->'rule'";
        // 批量反查只需引用、字段及插件声明，无需把每个应用的完整界面和规则快照载入工作台。
        String projection = bill
                ? "jsonb_build_object('fields',jsonb_path_query_array(body,'$.entities[*].fields[*]'),'masterData',body->'masterData','plugins',body->'plugins')"
                : "jsonb_build_object('source',body->'source','target',body->'target','plugins',body->'plugins')";
        String filter = "";
        if (bill && view != View.IMPACT) {
            projection += " || jsonb_build_object('commands',body->'commands','rules',body->'rules')";
            filter = "WHERE body->'plugins'->0 IS NOT NULL OR body->'commands'->0 IS NOT NULL OR body->'rules'->0 IS NOT NULL ";
        } else if (ruleBindings) {
            // 只提取已绑定的函数调用及单头字段，避免反序列化完整转换规则与归档单据体。
            String functions = "'strict $.** ? (@.kind == \"FUNCTION\")'";
            projection = "jsonb_build_object('plugins',body->'plugins','source',jsonb_build_object('fields',snapshot#>'{source,fields}'),"
                    + "'target',jsonb_build_object('fields',snapshot#>'{target,fields}'),'functions',jsonb_path_query_array(body," + functions + "))";
            filter = "WHERE body->'plugins'->0 IS NOT NULL OR jsonb_path_exists(body," + functions + ") ";
        }
        String sql = "SELECT id,owner,number,name,published_version," + projection + " AS content FROM ("
                + "SELECT a.id, " + key + " AS owner, " + (bill ? key : "a.number") + " AS number, " + (draft ? "a.name" : "b.name")
                + ", a.published_version, " + model + " AS body" + (ruleBindings ? ", " + content + " AS snapshot" : "") + " FROM " + table + " a "
                + (draft ? "" : "JOIN " + join + " AND b.published_version=a.published_version ")
                + "WHERE split_part(" + key + ",'.',1)||'.'||split_part(" + key + ",'.',2) IN (:apps)) documents "
                + filter + "ORDER BY id";
        jdbc.sql(sql).param("apps", apps).query(row -> {
            var document = json.readTree(row.getString("content"));
            String owner = row.getString("owner");
            int published = row.getInt("published_version");
            var item = resource(WorkspaceDirectory.owner(owner), bill ? "BILL" : "RULE", row.getString("id"), row.getString("number"), row.getString("name"),
                    published == 0 ? null : String.valueOf(published), bill ? (document.hasNonNull("masterData") ? "MASTER_DATA" : "BILL") : null);
            documents.add(new Document(item, draft ? DRAFT : item.publishedVersion(), document, false, ruleBindings ? RuleFields.read(document) : null));
        });
    }

    private Document flow(WorkspaceFlows.Snapshot snapshot, boolean earlierApproval) {
        String application = WorkspaceDirectory.owner(snapshot.objectKey());
        var version = snapshot.version() == 0 ? null : Integer.toString(snapshot.version());
        var row = resource(application, "FLOW", snapshot.id(), snapshot.code(), snapshot.name(), version, null);
        var content = json.createObjectNode().put("name", snapshot.name()).put("objectKey", snapshot.objectKey());
        if (snapshot.businessRevision() != null) {
            content.put("businessRevision", snapshot.businessRevision());
        }
        content.set("nodes", json.valueToTree(snapshot.nodes()));
        return new Document(row, version == null ? DRAFT : version, content, earlierApproval);
    }

    private static WorkspaceResourceVO resource(String app, String kind, String id, String key, String name, String version, String objectKind) {
        String status = id.startsWith("CODE:") ? "CODE" : version == null ? "DRAFT" : "PUBLISHED";
        return new WorkspaceResourceVO(app, kind, id, key, name, null, status, version, null, null, null, null, null, null, null, objectKind);
    }

    private static BizException unavailable() {
        return new BizException(ResultEnum.NOT_FOUND, "资源版本不存在或当前不可见，请刷新后重试");
    }
}
