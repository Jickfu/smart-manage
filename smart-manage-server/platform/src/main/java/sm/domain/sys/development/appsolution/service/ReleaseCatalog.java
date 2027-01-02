package sm.domain.sys.development.appsolution.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Catalog;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Replacement;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Resource;
import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.common.DesignApplications;
import sm.system.workflow.WorkflowDelivery;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 只读地对照草稿和正式定义。复制始终使用正式版，协同发布展示当前草稿。 */
@Component
@RequiredArgsConstructor
class ReleaseCatalog {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final BillDelivery bills;
    private final DirectoryCatalog directory;
    private final ObjectProvider<WorkflowDelivery> workflow;
    private final ObjectProvider<WorkspaceFlows> flowAccess;

    record Entry(Resource resource, int revision, String digest) {
    }

    record Source(DirectoryCatalog.Target app, Map<String, DirectoryCatalog.Local> menus, Map<String, Entry> entries, List<Replacement> replacements) {
        Catalog catalog() {
            return new Catalog(entries.values().stream().map(Entry::resource).toList(), replacements);
        }
    }

    Source load(String application, Mode mode) {
        SolutionChecks.application(application);
        var app = directory.target(application, false);
        check(app.appId() != null, "来源应用不存在");
        DesignApplications.require(jdbc, application.split("\\.")[0], application.split("\\.")[1], false);
        var menus = new TreeMap<>(directory.menus(app.appId(), false));
        var entries = new LinkedHashMap<String, Entry>();
        var objects = designs(application, mode, entries);
        conversions(application, mode, entries);
        reports(application, mode, entries);
        prints(application, mode, entries);
        home(application, mode, entries);
        flows(objects, entries);
        describeMenus(menus, entries);
        var replacements = mode == Mode.COPY
                ? bills.list().stream().filter(item -> "MASTER_DATA".equals(item.objectKind()))
                        .map(item -> new Replacement(item.objectKey(), item.name())).toList()
                : List.<Replacement>of();
        return new Source(app, menus, entries, replacements);
    }

    /** 未发布的草稿仅参与协同发布。已发布的指针须能定位快照，两种模式都不能用草稿代替缺失的基线。 */
    private static String definition(ResultSet row, Mode mode, String resource) throws SQLException {
        int version = row.getInt("published_version");
        String released = row.getString("definition");
        check(version == 0 || released != null, resource + " 缺少发布版本 V" + version);
        return mode == Mode.COPY ? released : row.getString("draft");
    }

    private java.util.Set<String> designs(String application, Mode mode, Map<String, Entry> entries) {
        var objects = new LinkedHashSet<String>();
        jdbc.query("""
            SELECT design.object_key,design.version,design.published_version,design.draft,release.definition
            FROM t_sys_bill_design design LEFT JOIN t_sys_bill_release release
            ON release.design_id=design.id AND release.published_version=design.published_version
            WHERE starts_with(design.object_key,?) ORDER BY design.object_key
            """, row -> {
            String key = row.getString(1);
            String body = definition(row, mode, "单据 " + key);
            if (body == null) {
                return;
            }
            var fields = new ArrayList<String>();
            var tables = new LinkedHashMap<String, String>();
            var names = new LinkedHashMap<String, String>();
            var dependencies = new LinkedHashSet<String>();
            var root = json.readTree(body);
            var model = root.has("definition") ? root.path("definition") : root;
            for (var section : model.path("entities")) {
                names.put(section.path("id").asString(), section.path("name").asString());
                tables.put(section.path("id").asString(), section.path("tableName").asString());
                for (var field : section.path("fields")) {
                    var reference = field.path("objectRef");
                    if (reference.isObject()) {
                        var target = reference.path("objectKey").asString();
                        dependencies.add("BILL:" + target);
                        fields.add(section.path("name").asString() + " / " + field.path("name").asString() + " → " + target);
                    }
                }
            }
            entries.put("BILL/" + key, new Entry(new Resource(Kind.BILL, key, model.path("name").asString(), row.getInt(3),
                    !row.getString(4).equals(row.getString(5)), model.hasNonNull("masterData"), List.copyOf(dependencies), tables, names, fields),
                    row.getInt(2), SolutionArchive.hash(body)));
            objects.add(key);
        }, application + ".");
        return objects;
    }

    private void conversions(String application, Mode mode, Map<String, Entry> entries) {
        jdbc.query("""
            SELECT rule.number,rule.version,rule.published_version,rule.changed,rule.source_key,rule.target_key,
                   rule.name,release.name,rule.draft,release.definition
              FROM t_sys_bill_conversion rule LEFT JOIN t_sys_bill_conversion_release release
                ON release.rule_id=rule.id AND release.published_version=rule.published_version
             WHERE starts_with(rule.source_key,?) ORDER BY rule.number
            """, row -> {
            String key = row.getString(1);
            String content = definition(row, mode, "转换规则 " + key);
            if (content == null) {
                return;
            }
            var from = row.getString(5);
            var to = row.getString(6);
            var body = json.readTree(content);
            var dependencies = new ArrayList<String>();
            if (!"CODE".equals(body.path("source").path("definitionSource").asString(""))) {
                dependencies.add("BILL:" + from);
            }
            if (!"CODE".equals(body.path("target").path("definitionSource").asString(""))) {
                dependencies.add("BILL:" + to);
            }
            if (dependencies.isEmpty()) {
                return;
            }
            entries.put("RULE/" + key, new Entry(new Resource(Kind.RULE, key, row.getString(mode == Mode.COPY ? 8 : 7), row.getInt(3), row.getBoolean(4), false,
                    dependencies, Map.of(), Map.of(), List.of(from + " → " + to)), row.getInt(2), SolutionArchive.hash(body.toString())));
        }, application + ".");
    }

    private void reports(String application, Mode mode, Map<String, Entry> entries) {
        jdbc.query("""
            SELECT report.report_key,report.version,report.published_version,report.draft,release.definition
              FROM t_sys_report report LEFT JOIN t_sys_report_version release
                ON release.report_id=report.id AND release.published_version=report.published_version
             WHERE starts_with(report.report_key,?) ORDER BY report.report_key
            """, row -> {
            String key = row.getString(1);
            String content = definition(row, mode, "报表 " + key);
            if (content == null) {
                return;
            }
            var body = json.readTree(content);
            var dependencies = new ArrayList<String>();
            dependencies.add("BILL:" + body.path("objectKey").asString());
            if (body.path("lines").hasNonNull("ruleNumber")) {
                dependencies.add("RULE:" + body.path("lines").path("ruleNumber").asString());
            }
            entries.put("REPORT/" + key, new Entry(new Resource(Kind.REPORT, key, body.path("name").asString(), row.getInt(3), !row.getString(4).equals(row.getString(5)),
                    false, dependencies, Map.of(), Map.of(), List.of("统计来源 " + body.path("objectKey").asString())), row.getInt(2), SolutionArchive.hash(body.toString())));
        }, application + ".");
    }

    private void prints(String application, Mode mode, Map<String, Entry> entries) {
        jdbc.query("""
            SELECT print.template_key,print.version,print.published_version,print.draft,release.definition
              FROM t_sys_print_template print LEFT JOIN t_sys_print_version release
                ON release.template_key=print.template_key AND release.published_version=print.published_version
             WHERE starts_with(print.template_key,?) ORDER BY print.template_key
            """, row -> {
            String key = row.getString(1);
            String content = definition(row, mode, "打印模板 " + key);
            if (content == null) {
                return;
            }
            var body = json.readTree(content);
            var source = body.path("sourceKey").asString();
            entries.put("PRINT/" + key, new Entry(new Resource(Kind.PRINT, key, body.path("name").asString(), row.getInt(3),
                    !row.getString(4).equals(row.getString(5)), false, List.of(body.path("purpose").asString() + ":" + source), Map.of(), Map.of(),
                    List.of("打印来源 " + source)), row.getInt(2), SolutionArchive.hash(body.toString())));
        }, application + ".");
    }

    private void home(String application, Mode mode, Map<String, Entry> entries) {
        jdbc.query("""
            SELECT home.version,home.published_version,home.draft,release.definition
              FROM t_sys_app_home home LEFT JOIN t_sys_app_home_version release
                ON release.application=home.application AND release.published_version=home.published_version
             WHERE home.application=?
            """, row -> {
            String content = definition(row, mode, "应用首页 " + application);
            if (content == null) {
                return;
            }
            var body = json.readTree(content);
            var dependencies = new LinkedHashSet<String>();
            var details = new ArrayList<String>();
            for (var card : body.path("cards")) {
                var key = card.path("reportKey").asString();
                dependencies.add("REPORT:" + key);
                details.add(card.path("title").asString() + " → " + key);
            }
            entries.put("HOME/" + application, new Entry(new Resource(Kind.HOME, application, "应用首页", row.getInt(2), !row.getString(3).equals(row.getString(4)),
                    false, List.copyOf(dependencies), Map.of(), Map.of(), details), row.getInt(1), SolutionArchive.hash(body.toString())));
        }, application);
    }

    private void flows(java.util.Set<String> objects, Map<String, Entry> entries) {
        var provider = workflow.getIfAvailable();
        var access = flowAccess.getIfAvailable();
        if (provider != null && access != null && access.canInspect() && !objects.isEmpty()) {
            var latest = new TreeMap<String, WorkflowDelivery.Option>();
            provider.catalog(objects).forEach(option -> latest.merge(option.code(), option, (left, right) -> left.version() > right.version() ? left : right));
            for (var flow : latest.values()) {
                var dependencies = new ArrayList<String>();
                dependencies.add("BILL:" + flow.business());
                flow.rules().forEach(rule -> dependencies.add("RULE:" + rule));
                entries.put("FLOW/" + flow.code(), new Entry(new Resource(Kind.FLOW, flow.code(), flow.name(), flow.version(), false, false,
                        dependencies, Map.of(), Map.of(), List.of("核对审批服务版本，不自动启用适用方案")), flow.version(), flow.business()));
            }
        }
    }

    private static void describeMenus(Map<String, DirectoryCatalog.Local> menus, Map<String, Entry> entries) {
        for (var local : menus.values()) {
            var menu = local.entry();
            if (menu == null || menu.group()) {
                continue;
            }
            var entry = entries.get((menu.report() ? "REPORT/" : "BILL/") + menu.objectKey());
            if (entry != null) {
                var item = entry.resource();
                var details = new ArrayList<>(item.details());
                details.add("入口 " + menu.name() + "（" + menu.number() + "）");
                entries.put(item.kind() + "/" + item.key(), new Entry(new Resource(item.kind(), item.key(), item.name(), item.version(), item.changed(),
                        item.master(), item.dependencies(), item.tables(), item.entityNames(), details), entry.revision(), entry.digest()));
            }
        }
    }

}
