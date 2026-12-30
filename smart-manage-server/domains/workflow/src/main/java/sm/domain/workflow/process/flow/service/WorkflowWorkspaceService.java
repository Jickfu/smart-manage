package sm.domain.workflow.process.flow.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.workflow.process.flow.constant.FlowPermission;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 工作台只消费设计摘要。业务类型与功能路径的映射、流程模型的读取均留在流程领域。 */
@Component
class WorkflowWorkspaceService implements WorkspaceFlows {
    private static final String SUMMARY = "SELECT id,code,name,business_type,published_version,update_time ";
    private static final String SCOPE = " FROM t_workflow_design WHERE business_type IN (:types) ";
    private static final String ORDER = " ORDER BY update_time DESC,code,id";
    private final JdbcClient jdbc;
    private final BusinessDirectory businesses;
    private final FeaturePathReader features;

    WorkflowWorkspaceService(JdbcTemplate jdbc, BusinessDirectory businesses, FeaturePathReader features) {
        this.jdbc = JdbcClient.create(jdbc);
        this.businesses = businesses;
        this.features = features;
    }

    public boolean canList() {
        return StpUtil.hasPermission(FlowPermission.DESIGN_LIST_PAGE);
    }

    public boolean canInspect() {
        return canList() && StpUtil.hasPermission(FlowPermission.DESIGN_DETAIL);
    }

    private Map<String, String> scope(String application, boolean detail) {
        if (!(detail ? canInspect() : canList())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "没有查看该流程的权限");
        }
        return businesses.workspaceFeatures(application, features);
    }

    @Override
    public Page page(Query query) {
        var types = scope(query.application(), false).keySet();
        if (types.isEmpty() || query.memberIds() != null && query.memberIds().isEmpty() && !query.excludeMembers()) {
            return new Page(0, List.of());
        }
        var parameters = new HashMap<String, Object>();
        parameters.put("types", types);
        String where = SCOPE;
        if (query.memberIds() != null && !query.memberIds().isEmpty()) {
            where += query.excludeMembers() ? " AND id::text NOT IN (:members)" : " AND id::text IN (:members)";
            parameters.put("members", query.memberIds());
        }
        if (query.id() != null) {
            where += " AND id::text=:id";
            parameters.put("id", query.id());
        }
        if (query.keyword() != null && !query.keyword().isBlank()) {
            where += " AND (strpos(lower(code),lower(:keyword))>0 OR strpos(lower(name),lower(:keyword))>0)";
            parameters.put("keyword", query.keyword().strip());
        }
        long count = jdbc.sql("SELECT count(*)" + where).params(parameters).query(Long.class).single();
        var records = jdbc.sql(SUMMARY + where + ORDER + " LIMIT :limit OFFSET :offset").params(parameters)
                .param("limit", query.limit()).param("offset", query.offset()).query(this::summary).list();
        return new Page(count, records);
    }

    @Override
    public void lock(String application, String id) {
        var types = scope(application, false).keySet();
        if (types.isEmpty() || jdbc.sql("SELECT id" + SCOPE + " AND id::text=:id FOR UPDATE")
                .param("types", types).param("id", id).query(Long.class).optional().isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "流程不存在或不属于当前应用");
        }
    }

    @Override
    public Usage usage(String application, String id) {
        var paths = scope(application, true);
        if (paths.isEmpty()) {
            return new Usage(null, List.of());
        }
        // 自动和脚本节点都能显式绑定服务。只读取结构化标识，不能从脚本正文推断调用。
        var services = new LinkedHashSet<String>();
        var business = jdbc.sql("""
            SELECT business_type, node->>'service' AS service
              FROM t_workflow_design
              LEFT JOIN LATERAL jsonb_array_elements(model::jsonb->'nodes') node ON node->>'type' IN ('service','script')
             WHERE id::text=:id AND business_type IN (:types)
            """).param("types", paths.keySet()).param("id", id).query((row, index) -> {
            String service = row.getString("service");
            if (service != null) {
                services.add(service);
            }
            return paths.get(row.getString("business_type")).replace('/', '.');
        }).list();
        return new Usage(business.isEmpty() ? null : business.getFirst(), List.copyOf(services));
    }

    @Override
    public List<Design> related(String application, String objectKey, String service, Set<String> codes) {
        var paths = scope(application, true);
        if (paths.isEmpty()) {
            return List.of();
        }
        var predicates = new ArrayList<String>();
        var parameters = new HashMap<String, Object>();
        parameters.put("types", paths.keySet());
        if (objectKey != null) {
            var types = boundTypes(paths, objectKey);
            if (!types.isEmpty()) {
                predicates.add("business_type IN (:bound)");
                parameters.put("bound", types);
            }
        }
        int separator = service == null ? -1 : service.indexOf(':');
        if (separator > 0) {
            // 转换是源单私有服务。新建草稿切换单据后可能仍留有旧节点，反查时必须同时匹配当前绑定对象。
            var owners = boundTypes(paths, service.substring(0, separator));
            if (!owners.isEmpty()) {
                predicates.add("(business_type IN (:owners) AND EXISTS (SELECT 1 FROM jsonb_array_elements(model::jsonb->'nodes') node WHERE node->>'type' IN ('service','script') AND node->>'service'=:service))");
                parameters.put("owners", owners);
                parameters.put("service", service);
            }
        }
        if (!codes.isEmpty()) {
            predicates.add("code IN (:codes)");
            parameters.put("codes", codes);
        }
        if (predicates.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SUMMARY + SCOPE + " AND (" + String.join(" OR ", predicates) + ")" + ORDER).params(parameters).query(this::summary).list();
    }

    private static List<String> boundTypes(Map<String, String> paths, String objectKey) {
        String feature = objectKey.replace('.', '/');
        return paths.entrySet().stream().filter(entry -> entry.getValue().equals(feature)).map(Map.Entry::getKey).toList();
    }

    private Design summary(ResultSet row, int index) throws SQLException {
        return new Design(row.getString("id"), row.getString("code"), row.getString("name"), row.getString("business_type"),
                row.getInt("published_version"), row.getObject("update_time", LocalDateTime.class));
    }
}
