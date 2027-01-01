package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping.CopyMember;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceGroupVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 开发分组与运行菜单独立。只迁移选中且新建的成员，保留空分组。 */
@Component
@RequiredArgsConstructor
class ReleaseGroups {
    private final JdbcTemplate jdbc;
    private final WorkspaceGrouping members;
    private final WorkspaceGroupService workspace;

    record Member(Kind kind, String sourceId, long groupId) {
    }

    record Snapshot(List<WorkspaceGroupVO> groups, List<Member> members) {
    }

    Snapshot snapshot(String source, long appId) {
        var groups = workspace.groups(source);
        var links = jdbc.query("""
            SELECT kind,resource_id,group_id FROM t_sys_workspace_member
            WHERE app_id=? AND kind IN ('BILL','RULE','REPORT','FLOW') ORDER BY kind,resource_id
            """, (row, index) -> new Member(Kind.valueOf(row.getString(1)), row.getString(2), row.getLong(3)), appId);
        return new Snapshot(groups, links);
    }

    void copy(String application, ReleasePlanner.Batch batch, Map<String, String> flowIds) {
        var snapshot = batch.grouping();
        if (snapshot.groups().isEmpty()) {
            return;
        }
        var identities = new HashMap<String, String>();
        // 转换规则归源单所在应用。沿用外部代码源单时，新规则仍归原应用，不能挂入副本的分组。
        var localRules = batch.conversions().stream().map(change -> change.source().item())
                .filter(rule -> rule.sourceKey().startsWith(application + ".")).map(rule -> rule.number()).collect(Collectors.toSet());
        // 同类成员一次查询新旧标识。流程的本地 ID 只能由工作流发布器返回。
        for (var kind : List.of(Kind.BILL, Kind.RULE, Kind.REPORT)) {
            var selected = batch.selection().items(kind).stream()
                    .filter(item -> kind != Kind.RULE || localRules.contains(item.targetKey())).toList();
            if (selected.isEmpty()) {
                continue;
            }
            var lookup = ids(kind, selected.stream().flatMap(item -> java.util.stream.Stream.of(item.key(), item.targetKey())).toArray(String[]::new));
            for (var item : selected) {
                check(lookup.containsKey(item.key()) && lookup.containsKey(item.targetKey()), "未找到分组成员对应的资源：" + item.key());
                identities.put(kind + "/" + lookup.get(item.key()), lookup.get(item.targetKey()));
            }
        }
        var assignments = new ArrayList<CopyMember>();
        for (var link : snapshot.members()) {
            String target = link.kind() == Kind.FLOW ? flowIds.get(link.sourceId()) : identities.get(link.kind() + "/" + link.sourceId());
            if (target != null) {
                assignments.add(new CopyMember(link.kind().name(), target, link.groupId()));
            }
        }
        members.copy(batch.selection().view().application(), application, snapshot.groups().stream().map(WorkspaceGroupVO::id).toList(), assignments);
    }

    private Map<String, String> ids(Kind kind, String[] keys) {
        String statement = switch (kind) {
            case BILL -> "SELECT object_key,id FROM t_sys_bill_design WHERE object_key=ANY(?)";
            case RULE -> "SELECT number,id FROM t_sys_bill_conversion WHERE number=ANY(?)";
            case REPORT -> "SELECT report_key,id FROM t_sys_report WHERE report_key=ANY(?)";
            default -> throw new IllegalArgumentException("不支持的分组类型");
        };
        var results = new HashMap<String, String>();
        jdbc.query(statement, (org.springframework.jdbc.core.RowCallbackHandler) row -> results.put(row.getString(1), row.getString(2)), (Object) keys);
        return results;
    }
}
