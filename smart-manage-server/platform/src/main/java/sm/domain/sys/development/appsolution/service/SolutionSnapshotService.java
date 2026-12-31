package sm.domain.sys.development.appsolution.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.contract.SolutionSnapshots;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class SolutionSnapshotService implements SolutionSnapshots {
    private final JdbcTemplate jdbc;
    private final SolutionArchive archive;
    private final JsonMapper json;

    @Override
    public JsonNode release(long solutionId, String release) {
        SolutionChecks.release(release);
        var rows = jdbc.query("SELECT archive,digest FROM t_sys_app_solution_release WHERE solution_id=? AND release=?",
                (row, index) -> manifest(row.getBytes(1), row.getString(2)), solutionId, release);
        check(rows.size() == 1, "方案发布记录不存在");
        return rows.getFirst();
    }

    @Override
    public Map<Long, JsonNode> latest(Set<String> applications) {
        var snapshots = new LinkedHashMap<Long, JsonNode>();
        jdbc.query("""
            SELECT solution.id,version.archive,version.digest FROM t_sys_app_solution solution
            JOIN t_sys_app_solution_release version ON version.solution_id=solution.id AND version.release=solution.latest
            WHERE solution.application=ANY(?) ORDER BY solution.number
            """, (RowCallbackHandler) row -> snapshots.put(row.getLong(1), manifest(row.getBytes(2), row.getString(3))), (Object) applications.toArray(String[]::new));
        return snapshots;
    }

    private JsonNode manifest(byte[] content, String digest) {
        var bundle = archive.parse(content);
        check(digest.equals(bundle.digest()), "历史方案内容与登记的摘要不一致");
        return json.valueToTree(bundle.manifest());
    }
}
