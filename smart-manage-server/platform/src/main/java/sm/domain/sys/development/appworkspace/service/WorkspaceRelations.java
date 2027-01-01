package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;

/** 从当前保存的设计中读取直接关联。只解析明确声明的对象、转换和服务，不猜测脚本里的依赖。 */
@Component
class WorkspaceRelations {
    private final JdbcClient jdbc;
    private final WorkspaceResources resources;
    private final WorkspaceDirectory directory;
    private final WorkspaceAccess access;
    private final BillObjectCatalogService objects;

    WorkspaceRelations(JdbcTemplate jdbc, WorkspaceResources resources, WorkspaceDirectory directory, WorkspaceAccess access, BillObjectCatalogService objects) {
        this.jdbc = JdbcClient.create(jdbc);
        this.resources = resources;
        this.directory = directory;
        this.access = access;
        this.objects = objects;
    }

    List<WorkspaceResourceVO> direct(WorkspaceResourceVO source) {
        var links = new Links();
        String app = source.application();
        String number = source.number();
        switch (source.kind()) {
            case "BILL" -> {
                references(source, links);
                if (access.allowed("REPORT", true)) {
                    jdbc.sql("SELECT report_key,source_version FROM t_sys_report WHERE source_key=:key")
                            .param("key", number).query(row -> {
                                links.add(app, "REPORT", row.getString(1), "统计来源 · V" + row.getInt(2));
                            });
                }
                if (access.allowed("RULE", true)) {
                    jdbc.sql("SELECT number,source_key,source_version,target_version FROM t_sys_bill_conversion WHERE source_key=:key OR target_key=:key")
                            .param("key", number).query(row -> {
                                String key = row.getString("source_key");
                                links.add(WorkspaceDirectory.owner(key), "RULE", row.getString("number"), number.equals(key) ? "作为转换源单 · V" + row.getInt("source_version") : "作为转换目标单 · V" + row.getInt("target_version"));
                            });
                }
            }
            case "REPORT" -> links.bill(source.sourceKey(), "统计来源 · V" + source.sourceVersion());
            case "RULE" -> {
                links.bill(source.sourceKey(), "转换源单 · V" + source.sourceVersion());
                links.bill(source.targetKey(), "转换目标单 · V" + source.targetVersion());
            }
            case "FLOW" -> {
                var usage = access.flows().usage(app, source.resourceId());
                if (usage.objectKey() != null) {
                    links.business = usage.objectKey();
                    links.bill(usage.objectKey(), "适用业务对象");
                    // 转换服务为绑定对象的私有服务，完整匹配业务键及规则编码，排除同名普通服务。
                    String prefix = usage.objectKey() + ":";
                    usage.services().stream().filter(service -> service.startsWith(prefix)).forEach(service -> links.add(app, "RULE", service.substring(prefix.length()), "流程草稿 · 节点调用"));
                }
            }
            case "SOLUTION" -> members(source, links);
            default -> throw new IllegalStateException("未知资源类型");
        }
        if (!"SOLUTION".equals(source.kind()) && access.allowed("SOLUTION", true)) {
            solutions(source, links);
        }
        var result = new ArrayList<WorkspaceResourceVO>();
        var apps = directory.catalog().stream().map(item -> item.domain() + "." + item.app()).collect(Collectors.toSet());
        links.targets.forEach((target, labels) -> {
            if (apps.contains(target.application())) {
                for (var item : resources.related(target.application(), target.kind(), labels.keySet())) {
                    if ("FLOW".equals(source.kind()) && "RULE".equals(item.kind()) && !item.sourceKey().equals(links.business)) {
                        continue;
                    }
                    result.add(item.related(String.join("、", labels.get(item.number()))));
                }
            }
        });
        if (!"FLOW".equals(source.kind()) && !"REPORT".equals(source.kind()) && access.allowed("FLOW", true)) {
            String key = "BILL".equals(source.kind()) ? number : null;
            String service = "RULE".equals(source.kind()) ? source.sourceKey() + ":" + number : null;
            var designs = access.flows().related(app, key, service, links.flows.keySet());
            var groups = directory.memberships(directory.require(app), "FLOW");
            for (var item : resources.flows(app, groups, designs)) {
                result.add(item.related(links.flows.getOrDefault(item.number(), key != null ? "适用审批流程" : "流程草稿 · 节点调用本规则")));
            }
        }
        return result;
    }

    private void references(WorkspaceResourceVO source, Links links) {
        String key = source.number();
        if (access.allowed("DESIGN", true)) {
            jdbc.sql("""
                SELECT DISTINCT design.object_key,ref->>'objectKey',ref->>'version'
                  FROM t_sys_bill_design design
                 CROSS JOIN LATERAL jsonb_path_query(coalesce(design.draft::jsonb->'definition',design.draft::jsonb),'$.entities[*].fields[*].objectRef') ref
                 WHERE ref->>'objectKey' IS NOT NULL AND (design.object_key=:key OR ref->>'objectKey'=:key)
                """).param("key", key).query(row -> {
                links.reference(key, row.getString(1), row.getString(2), row.getInt(3));
            });
        }
        if (access.allowed("CODE", true)) {
            for (var code : objects.codeDefinitions(null)) {
                Stream.concat(code.fields().stream(), code.entries().stream().flatMap(entry -> entry.fields().stream()))
                        .filter(field -> field.objectRef() != null).forEach(field -> links.reference(key, code.objectKey(), field.objectRef().objectKey(), field.objectRef().version()));
            }
        }
    }

    private void members(WorkspaceResourceVO source, Links links) {
        jdbc.sql("""
            SELECT item.kind,item.number,item.version FROM t_sys_app_solution solution
             CROSS JOIN LATERAL (
                SELECT 'BILL' AS kind,value AS number,NULL AS version FROM jsonb_array_elements_text(solution.members::jsonb->'bills')
                UNION ALL SELECT 'RULE',value,NULL FROM jsonb_array_elements_text(solution.members::jsonb->'rules')
                UNION ALL SELECT 'REPORT',value,NULL FROM jsonb_array_elements_text(solution.members::jsonb->'reports')
                UNION ALL SELECT 'FLOW',value->>'key',value->>'version' FROM jsonb_array_elements(solution.members::jsonb->'flows')
             ) item
             WHERE solution.id=:id
            """).param("id", Long.valueOf(source.resourceId())).query(row -> {
            String number = row.getString("number");
            String kind = row.getString("kind");
            if ("FLOW".equals(kind)) {
                links.flows.put(number, "方案选用 V" + row.getString("version"));
            } else {
                links.add(source.application(), kind, number, "方案草稿 · 成员");
            }
        });
    }

    private void solutions(WorkspaceResourceVO source, Links links) {
        if ("FLOW".equals(source.kind())) {
            jdbc.sql("""
                SELECT number, item->>'version' FROM t_sys_app_solution
                 CROSS JOIN LATERAL jsonb_array_elements(members::jsonb->'flows') item
                 WHERE application=:app AND item->>'key'=:number
                """).param("app", source.application()).param("number", source.number()).query(row -> {
                links.add(source.application(), "SOLUTION", row.getString(1), "所属方案 · 选用 V" + row.getString(2));
            });
            return;
        }
        String memberType = switch (source.kind()) {
            case "BILL" -> "bills";
            case "REPORT" -> "reports";
            case "RULE" -> "rules";
            default -> throw new IllegalStateException("未知方案成员类型");
        };
        jdbc.sql("SELECT number FROM t_sys_app_solution WHERE application=:app AND jsonb_exists(members::jsonb -> :memberType,:number)")
                .param("app", source.application()).param("memberType", memberType).param("number", source.number()).query(String.class).list()
                .forEach(number -> links.add(source.application(), "SOLUTION", number, "所属方案 · 草稿"));
    }

    private record Target(String application, String kind) {
    }

    /** 同一资源可能被多个字段引用。先去重，再按应用和类别批量读取有权限的目标摘要。 */
    private static class Links {
        final Map<Target, Map<String, Set<String>>> targets = new LinkedHashMap<>();
        final Map<String, String> flows = new LinkedHashMap<>();
        String business;

        void reference(String key, String from, String to, int version) {
            // 设计草稿可以保留尚未选完的引用。未指定对象归属和绑定版本时不能建立可导航的关联。
            if (version < 1 || to == null || to.indexOf('.') < 1 || to.lastIndexOf('.') <= to.indexOf('.')) {
                return;
            }
            if (key.equals(from)) {
                bill(to, "引用对象 · 绑定 V" + version);
            } else if (key.equals(to)) {
                bill(from, "引用本对象 V" + version);
            }
        }

        void bill(String key, String label) {
            add(WorkspaceDirectory.owner(key), "BILL", key, label);
        }

        void add(String application, String kind, String number, String label) {
            targets.computeIfAbsent(new Target(application, kind), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(number, ignored -> new LinkedHashSet<>()).add(label);
        }
    }
}
