package sm.domain.sys.development.appsolution.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appsolution.model.form.SolutionPageForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionDownloadVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionReleaseVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionRunVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;
import sm.domain.sys.development.common.PublicationLimits;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

/** 版本内容与执行明细只追加，安装指针只引用已经成功的记录。 */
@Component
@RequiredArgsConstructor
class SolutionLedger implements SolutionOwnership {
    private final JdbcTemplate jdbc;
    private final CurrentUserContext user;
    private final JsonMapper json;

    @Override
    public void requireLocalPublication(String kind, String key) {
        requireLocalPublications(List.of(new ResourceKey(kind, key)));
    }

    record ResourceKey(String kind, String key) {
    }

    void requireLocalPublications(List<ResourceKey> resources) {
        // 来源端与安装端都有成员记录，只有目标安装指针才代表外部托管。按类型与编码成对匹配，避免同码误判。
        var owners = jdbc.queryForList("""
                SELECT installed.number FROM t_sys_app_solution_member member
                JOIN t_sys_app_solution_install installed ON installed.lineage = member.lineage
                JOIN unnest(?::text[], ?::text[]) AS selected(kind,resource_key)
                  ON selected.kind=member.kind AND selected.resource_key=member.resource_key
                ORDER BY installed.number LIMIT 1
                """, String.class, resources.stream().map(ResourceKey::kind).toArray(String[]::new), resources.stream().map(ResourceKey::key).toArray(String[]::new));
        if (!owners.isEmpty()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "该资源由已安装的应用方案「" + owners.getFirst() + "」管理，请通过方案升级发布");
        }
    }

    record Installed(String lineage, String application, String release, String digest, int version, Map<String, SolutionMigrations.Origin> origins) {
    }

    record Baseline(String kind, String key, int version, String digest) {
        String identity() {
            return kind + "/" + key;
        }
    }

    void limitLockWait() {
        PublicationLimits.limitLockWait(jdbc);
    }

    void lock(String key) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", Object.class, "app-solution/" + key);
    }

    List<SolutionReleaseVO> releases(long id) {
        return jdbc.query("""
            SELECT release, description, digest, create_time FROM t_sys_app_solution_release
            WHERE solution_id=? ORDER BY create_time DESC, id DESC
            """, (row, index) -> new SolutionReleaseVO(row.getString(1), row.getString(2), row.getString(3), row.getTimestamp(4).toLocalDateTime()), id);
    }

    /** 来源方案的成员基线随发布原子更新。编辑中的选择和成员独立换版均不能改变上次交付版本。 */
    Map<String, Integer> publishedVersions(String lineage) {
        return jdbc.query("""
            SELECT kind,resource_key,local_version FROM t_sys_app_solution_member WHERE lineage=?
            """, (row, index) -> Map.entry(row.getString(1) + ":" + row.getString(2), row.getInt(3)), lineage)
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** 只返回候选目录中已纳管的成员，不泄露其他方案的名称及来源身份。保存和发布仍独立复核归属。 */
    List<String> managedKeys(List<String> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        return jdbc.queryForList("""
            SELECT kind || ':' || resource_key FROM t_sys_app_solution_member
            WHERE (kind || ':' || resource_key) = ANY(?)
            ORDER BY kind,resource_key
            """, String.class, (Object) candidates.toArray(String[]::new));
    }

    SolutionDownloadVO download(long id, String release) {
        var files = jdbc.query("""
            SELECT solution.number,version.archive FROM t_sys_app_solution_release version
            JOIN t_sys_app_solution solution ON solution.id=version.solution_id
            WHERE version.solution_id=? AND version.release=?
            """, (row, index) -> new SolutionDownloadVO(row.getString(1) + "-" + release + ".zip", row.getBytes(2)), id, release);
        check(files.size() == 1, "方案发布记录不存在");
        return files.getFirst();
    }

    void freeze(long id, SolutionPackage bundle, byte[] archive) {
        var manifest = bundle.manifest();
        current(jdbc.update("""
            INSERT INTO t_sys_app_solution_release(id,solution_id,release,description,digest,archive,create_user)
            VALUES (?,?,?,?,?,?,?)
            """, com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(), id, manifest.release(), manifest.description(), bundle.digest(), archive, user.getUserId()) == 1);
    }

    Installed installed(String number) {
        return jdbc.query("""
            SELECT installed.lineage,run.application,run.release,run.digest,installed.version,run.items,
                   run.status='SUCCESS' AND run.number=installed.number AND run.lineage=installed.lineage AS confirmed
            FROM t_sys_app_solution_install installed JOIN t_sys_app_solution_run run ON run.request_id=installed.request_id
            WHERE installed.number=?
            """, (row, index) -> {
            // 只认同一方案的成功回执，不能从最近一次预检或失败升级推断来源版本。
            check(row.getBoolean("confirmed"), "方案安装指针与成功回执不匹配，请核对安装记录");
            var origins = new TreeMap<String, SolutionMigrations.Origin>();
            for (var step : json.readValue(row.getString("items"), SolutionStepVO[].class)) {
                if (SolutionPackage.BILL.equals(step.kind())) {
                    origins.put(step.key(), new SolutionMigrations.Origin(step.sourceVersion(), step.sourceDigest()));
                }
            }
            return new Installed(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getInt(5), origins);
        }, number).stream().findFirst().orElse(null);
    }

    void verifyOrigin(Manifest manifest) {
        check(!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM t_sys_app_solution WHERE number=? OR lineage=?)
                OR EXISTS(SELECT 1 FROM t_sys_app_solution_install WHERE lineage=? AND number<>?)
            """, Boolean.class, manifest.number(), manifest.lineage(), manifest.lineage(), manifest.number())),
                "方案身份已由本地开发方案或另一安装记录占用，不能接管");
    }

    /** 草稿只保存手选资源。首页在确认目录时自动纳入，不能阻止同应用其他方案保存资源草稿。 */
    void verifyDraft(String lineage, Selection selection) {
        verifyOwnership(lineage, selection, null, true);
    }

    Map<String, Baseline> verifyOwnership(Manifest manifest) {
        String home = manifest.ofKind(SolutionPackage.HOME).isEmpty() ? null : manifest.application();
        return verifyOwnership(manifest.lineage(), manifest.selection(), home, false);
    }

    /** 一次读取方案上次的全部基线及此次新增成员的归属。正式发布和安装均不允许移除已纳管的首页。 */
    private Map<String, Baseline> verifyOwnership(String lineage, Selection selection, String home, boolean draft) {
        var expected = new HashSet<String>();
        selection.bills().forEach(key -> expected.add(SolutionPackage.BILL + "/" + key));
        selection.rules().forEach(key -> expected.add(SolutionPackage.RULE + "/" + key));
        selection.reports().forEach(key -> expected.add(SolutionPackage.REPORT + "/" + key));
        selection.prints().forEach(key -> expected.add(SolutionPackage.PRINT + "/" + key));
        if (home != null) {
            expected.add(SolutionPackage.HOME + "/" + home);
        }
        String[] flowKeys = selection.flows().stream().map(flow -> flow.key()).toArray(String[]::new);
        for (String key : flowKeys) {
            expected.add(SolutionPackage.FLOW + "/" + key);
        }
        return jdbc.query("""
            SELECT kind,resource_key,local_version,digest,lineage FROM t_sys_app_solution_member
            WHERE (lineage=? AND (NOT ? OR kind<>'HOME'))
               OR (kind='BILL' AND resource_key=ANY(?)) OR (kind='RULE' AND resource_key=ANY(?)) OR (kind='FLOW' AND resource_key=ANY(?))
               OR (kind='PRINT' AND resource_key=ANY(?)) OR (kind='REPORT' AND resource_key=ANY(?)) OR (kind='HOME' AND resource_key=?)
            """, (row, index) -> {
            var item = new Baseline(row.getString(1), row.getString(2), row.getInt(3), row.getString(4));
            check(lineage.equals(row.getString(5)), "资源已经由其他方案管理 " + item.key());
            check(expected.contains(item.identity()), "不能移除已发布的受管资源 " + item.key());
            return item;
        }, lineage, draft, selection.bills().toArray(String[]::new), selection.rules().toArray(String[]::new), flowKeys, selection.prints().toArray(String[]::new), selection.reports().toArray(String[]::new), home)
                .stream().collect(Collectors.toMap(Baseline::identity, value -> value));
    }

    void record(Manifest manifest, List<Baseline> members) {
        for (var member : members) {
            current(jdbc.update("""
                INSERT INTO t_sys_app_solution_member(kind,resource_key,lineage,local_version,digest) VALUES (?,?,?,?,?)
                ON CONFLICT (kind,resource_key) DO UPDATE SET local_version=excluded.local_version,digest=excluded.digest
                WHERE t_sys_app_solution_member.lineage=excluded.lineage
                """, member.kind(), member.key(), manifest.lineage(), member.version(), member.digest()) == 1);
        }
    }

    void activate(Manifest manifest, String requestId, Installed previous) {
        if (previous == null) {
            current(jdbc.update("INSERT INTO t_sys_app_solution_install(number,lineage,request_id) VALUES(?,?,?)",
                    manifest.number(), manifest.lineage(), requestId) == 1);
        } else {
            current(jdbc.update("""
                UPDATE t_sys_app_solution_install SET request_id=?, version=version+1
                WHERE number=? AND lineage=? AND version=?
                """, requestId, manifest.number(), manifest.lineage(), previous.version()) == 1);
        }
    }

    SolutionRunVO existing(String requestId, String planId, String digest) {
        return jdbc.query("SELECT * FROM t_sys_app_solution_run WHERE request_id=?", (row, index) -> {
            check(row.getLong("create_user") == user.getUserId() && digest.equals(row.getString("digest")) && planId.equals(row.getString("plan_id")),
                    "该请求标识已用于其他安装计划");
            return run(row);
        }, requestId).stream().findFirst().orElse(null);
    }

    SolutionRunVO append(SolutionPackage bundle, String requestId, String planId, String status, String message, List<SolutionStepVO> steps) {
        var manifest = bundle.manifest();
        current(jdbc.update("""
            INSERT INTO t_sys_app_solution_run(request_id,number,lineage,name,application,release,digest,plan_id,status,message,items,create_user)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
            """, requestId, manifest.number(), manifest.lineage(), manifest.name(), manifest.application(), manifest.release(), bundle.digest(),
                planId, status, message, json.writeValueAsString(steps), user.getUserId()) == 1);
        return existing(requestId, planId, bundle.digest());
    }

    private SolutionRunVO run(ResultSet row) throws SQLException {
        return new SolutionRunVO(row.getString("request_id"), row.getString("number"), row.getString("name"), row.getString("application"),
                row.getString("release"), row.getString("digest"), row.getString("status"), row.getString("message"), row.getTimestamp("create_time").toLocalDateTime(),
                List.of(json.readValue(row.getString("items"), SolutionStepVO[].class)));
    }

    PageData<SolutionRunVO> history(SolutionPageForm query, boolean latestOnly) {
        String keyword = query.getKeyword() == null ? "" : query.getKeyword().strip();
        String from = " FROM t_sys_app_solution_run run " + (latestOnly ? " JOIN t_sys_app_solution_install installed ON installed.request_id=run.request_id " : "")
                + " WHERE (strpos(lower(run.name),lower(?))>0 OR strpos(run.number,lower(?))>0 OR run.request_id=?)"
                + " AND (?::text IS NULL OR run.application=?)";
        String application = query.getApplication();
        long count = jdbc.queryForObject("SELECT count(*)" + from, Long.class, keyword, keyword, keyword, application, application);
        var records = jdbc.query("SELECT run.*" + from + " ORDER BY run.create_time DESC,run.request_id LIMIT ? OFFSET ?",
                (row, index) -> run(row), keyword, keyword, keyword, application, application, query.getPageSize(), (query.getPageNum() - 1L) * query.getPageSize());
        return PageData.of(count, query.getPageNum(), query.getPageSize(), records);
    }
}
