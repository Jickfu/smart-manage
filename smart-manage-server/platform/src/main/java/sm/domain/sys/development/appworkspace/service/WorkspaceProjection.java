package sm.domain.sys.development.appworkspace.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.model.form.WorkspacePageForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

/** 只读摘要直接取自各资源的权威记录。先合并并过滤可见项，再统一分页，避免另建需要同步的资源副本。 */
@Component
class WorkspaceProjection {
    private static final String DESIGNS = """
        SELECT design.id::text AS resource_id,design.object_key AS number,design.name,
               CASE WHEN design.draft::jsonb #>> '{definition,masterData}' IS NOT NULL THEN 'MASTER_DATA' ELSE 'BILL' END AS object_kind,
               CASE WHEN design.published_version=0 THEN 'DRAFT' ELSE 'PUBLISHED' END AS status,
               CASE WHEN design.draft<>release.definition THEN design.draft END AS draft,
               CASE WHEN design.draft<>release.definition THEN release.definition END AS definition,
               nullif(design.published_version,0)::text AS published_version,design.update_time,
               NULL::text AS source_key,NULL::text AS target_key,NULL::integer AS source_version,NULL::integer AS target_version
          FROM t_sys_bill_design design
          LEFT JOIN t_sys_bill_release release ON release.design_id=design.id AND release.published_version=design.published_version
         WHERE starts_with(design.object_key,:prefix)
        """;
    private static final String CODES = """
        SELECT 'CODE:'||code.object_key AS resource_id,code.object_key AS number,code.name,code.object_kind,'CODE' AS status,NULL::text AS draft,NULL::text AS definition,
               code.version::text AS published_version,NULL::timestamp AS update_time,NULL::text AS source_key,NULL::text AS target_key,NULL::integer AS source_version,NULL::integer AS target_version
          FROM (VALUES :codes) AS code(object_key,name,version,object_kind)
          JOIN t_sys_feature feature ON feature.app_id=:app AND feature.feature_key=replace(code.object_key,'.','/')
        """;
    private static final String RULES = """
        SELECT id::text AS resource_id,number,name,
               CASE WHEN published_version=0 THEN 'DRAFT' WHEN changed THEN 'CHANGED' ELSE 'PUBLISHED' END AS status,
               nullif(published_version,0)::text AS published_version,update_time,source_key,target_key,source_version,target_version
          FROM t_sys_bill_conversion WHERE starts_with(source_key,:prefix)
        """;
    private static final String REPORTS = """
        SELECT report.id::text AS resource_id,report.report_key AS number,report.name,
               CASE WHEN report.published_version=0 THEN 'DRAFT' WHEN report.draft IS DISTINCT FROM release.definition THEN 'CHANGED' ELSE 'PUBLISHED' END AS status,
               nullif(report.published_version,0)::text AS published_version,report.update_time,report.source_key,NULL::text AS target_key,
               report.source_version,NULL::integer AS target_version
          FROM t_sys_report report LEFT JOIN t_sys_report_version release
            ON release.report_id=report.id AND release.published_version=report.published_version
         WHERE starts_with(report.report_key,:prefix)
        """;
    private static final String SOLUTIONS = """
        SELECT id::text AS resource_id,number,name,CASE WHEN latest IS NULL THEN 'DRAFT' ELSE 'PUBLISHED' END AS status,
               latest AS published_version, update_time,NULL::text AS source_key,NULL::text AS target_key,NULL::integer AS source_version,NULL::integer AS target_version
          FROM t_sys_app_solution WHERE application=:application
        """;

    private final JdbcClient jdbc;
    private final WorkspaceAccess access;
    private final BillObjectCatalogService objects;

    WorkspaceProjection(JdbcTemplate jdbc, WorkspaceAccess access, BillObjectCatalogService objects) {
        this.jdbc = JdbcClient.create(jdbc);
        this.access = access;
        this.objects = objects;
    }

    PageData<WorkspaceResourceVO> query(long appId, WorkspacePageForm request, Set<String> related) {
        String application = request.getApplication();
        String kind = request.getKind();
        var params = new HashMap<String, Object>();
        params.put("app", appId);
        params.put("application", application);
        params.put("prefix", application + ".");
        params.put("kind", kind);
        var select = switch (kind) {
            case "BILL" -> bills(application, params, related != null);
            case "RULE" -> RULES;
            case "REPORT" -> REPORTS;
            case "SOLUTION" -> SOLUTIONS;
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "无效的资源类型");
        };
        int page = request.getPageNum();
        int size = request.getPageSize();
        if (select.isEmpty()) {
            return PageData.of(0, page, size, List.of());
        }
        String from = " FROM (" + select + """
             ) resource LEFT JOIN t_sys_workspace_member member
               ON member.app_id=:app AND member.kind=:kind AND member.resource_id=resource.resource_id
             WHERE true
            """;
        if ("BILL".equals(kind) && request.getObjectKind() != null) {
            from += " AND resource.object_kind=:objectKind";
            params.put("objectKind", request.getObjectKind());
        }
        if (request.getGroupId() != null) {
            from += " AND member.group_id=:groupId";
            params.put("groupId", request.getGroupId());
        } else if (request.isUngrouped()) {
            from += " AND member.group_id IS NULL";
        }
        if (request.getKeyword() != null && !request.getKeyword().isBlank()) {
            from += " AND (strpos(lower(resource.name),lower(:keyword))>0 OR strpos(lower(resource.number),lower(:keyword))>0)";
            params.put("keyword", request.getKeyword().strip());
        }
        if (request.getResourceId() != null) {
            from += " AND resource.resource_id=:id";
            params.put("id", request.getResourceId());
        }
        long total = 0;
        String suffix = " ORDER BY resource.update_time DESC NULLS LAST, resource.number, resource.resource_id";
        if (related != null) {
            from += " AND resource.number IN (:numbers)";
            params.put("numbers", related);
        } else {
            total = jdbc.sql("SELECT count(*)" + from).params(params).query(Long.class).single();
            suffix += " LIMIT :limit OFFSET :offset";
            params.put("limit", size);
            params.put("offset", (long) (page - 1) * size);
        }
        var rows = jdbc.sql("SELECT resource.*,member.group_id" + from + suffix).params(params)
                .query((row, index) -> new WorkspaceResourceVO(application, kind, row.getString("resource_id"), row.getString("number"),
                        row.getString("name"), row.getObject("group_id", Long.class), status(kind, row), row.getString("published_version"),
                        row.getObject("update_time", LocalDateTime.class), row.getString("source_key"), row.getString("target_key"), row.getObject("source_version", Integer.class), row.getObject("target_version", Integer.class), null, null,
                        "BILL".equals(kind) ? row.getString("object_kind") : null))
                .list();
        return PageData.of(related == null ? total : rows.size(), page, size, rows);
    }

    private String status(String kind, ResultSet row) throws SQLException {
        // 仅对本页文本不一致的设计复用发布器的比较规则。相同快照不传正文，避免逐行回查。
        if ("BILL".equals(kind)) {
            String draft = row.getString("draft");
            if (draft != null && !objects.sameDefinition(draft, row.getString("definition"))) {
                return "CHANGED";
            }
        }
        return row.getString("status");
    }

    private String bills(String application, Map<String, Object> params, boolean detail) {
        var parts = new ArrayList<String>();
        if (access.allowed("DESIGN", detail)) {
            parts.add(DESIGNS);
        }
        if (access.allowed("CODE", detail)) {
            var values = objects.codeDefinitions(application).stream().map(item -> new Object[]{item.objectKey(), item.name(), item.version(), item.objectKind()}).toList();
            if (!values.isEmpty()) {
                params.put("codes", values);
                parts.add(CODES);
            }
        }
        return String.join(" UNION ALL ", parts);
    }

    void lock(WorkspaceResourceVO row) {
        if ("CODE".equals(row.status())) {
            return;
        }
        String table = switch (row.kind()) {
            case "BILL" -> "t_sys_bill_design";
            case "RULE" -> "t_sys_bill_conversion";
            case "REPORT" -> "t_sys_report";
            case "SOLUTION" -> "t_sys_app_solution";
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "无效的资源类型");
        };
        if (jdbc.sql("SELECT id FROM " + table + " WHERE id=:id FOR UPDATE").param("id", Long.valueOf(row.resourceId())).query(Long.class).optional().isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "资源已不存在");
        }
    }
}
