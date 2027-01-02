package sm.domain.sys.development.report.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery.Published;
import sm.domain.sys.development.report.model.vo.HomeDesignVO;
import sm.domain.sys.development.report.model.vo.ReportDesignVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 设计、发布和现场基线使用同一个版本指针。草稿不得进入运行查询。 */
@Component
@RequiredArgsConstructor
class ReportStore {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    record State(long id, int version, int publishedVersion, Long featureId, ReportDefinition draft, ReportDefinition released) {
        ReportDesignVO view() {
            return new ReportDesignVO(id, version, publishedVersion, version > 0 && !draft.equals(released), draft, released);
        }

        Published<ReportDefinition> publication() {
            return released == null ? null : new Published<>(publishedVersion, released, !released.equals(draft));
        }
    }

    record Home(int version, int publishedVersion, HomeLayout draft, HomeLayout released) {
        HomeDesignVO view() {
            return new HomeDesignVO(version, publishedVersion, version > 0 && !draft.equals(released), draft, released);
        }

        Published<HomeLayout> publication() {
            return released == null ? null : new Published<>(publishedVersion, released, !released.equals(draft));
        }
    }
    private static final String REPORTS = """
        SELECT report.id,report.version,report.published_version,report.feature_id,report.draft,release.definition
          FROM t_sys_report report LEFT JOIN t_sys_report_version release
            ON release.report_id=report.id AND release.published_version=report.published_version
        """;
    private State state(ResultSet row, int index) throws SQLException {
        int version = row.getInt("published_version");
        return new State(row.getLong("id"), row.getInt("version"), version, row.getObject("feature_id", Long.class),
                json.readValue(row.getString("draft"), ReportDefinition.class), version == 0 ? null : json.readValue(row.getString("definition"), ReportDefinition.class));
    }

    State open(String application, Long id) {
        ReportChecks.parts(application);
        var items = jdbc.query(REPORTS + " WHERE report.id=? AND starts_with(report.report_key,?)", this::state, id, application + ".");
        if (items.isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "报表不存在");
        }
        return items.getFirst();
    }

    State find(String key) {
        return jdbc.query(REPORTS + " WHERE report.report_key=?", this::state, key).stream().findFirst().orElse(null);
    }

    List<ReportDefinition> dependingOn(Set<String> rules) {
        return rules.isEmpty() ? List.of() : jdbc.query("""
            SELECT release.definition FROM t_sys_report report
            JOIN t_sys_report_version release ON release.report_id=report.id AND release.published_version=report.published_version
            WHERE release.definition::jsonb#>>'{lines,ruleNumber}'=ANY(?)
            ORDER BY report.report_key
            """, (row, index) -> json.readValue(row.getString(1), ReportDefinition.class), (Object) rules.toArray(String[]::new));
    }

    List<Published<ReportDefinition>> published() {
        return jdbc.query(REPORTS + " WHERE report.published_version>0 ORDER BY report.report_key", this::state).stream().map(State::publication).toList();
    }

    Map<String, Published<ReportDefinition>> applicationReports(String application, boolean share) {
        return jdbc.query(REPORTS + " WHERE starts_with(report.report_key,?) AND report.published_version>0 ORDER BY report.report_key" + (share ? " FOR SHARE OF report" : ""), this::state, application + ".")
                .stream().map(State::publication).collect(Collectors.toMap(item -> item.definition().reportKey(), item -> item));
    }

    Home home(String application) {
        return jdbc.query("""
            SELECT home.version,home.published_version,home.draft,release.definition
              FROM t_sys_app_home home LEFT JOIN t_sys_app_home_version release
                ON release.application=home.application AND release.published_version=home.published_version
             WHERE home.application=?
            """, (row, index) -> new Home(row.getInt(1), row.getInt(2), json.readValue(row.getString(3), HomeLayout.class),
                row.getInt(2) == 0 ? null : json.readValue(row.getString(4), HomeLayout.class)), application)
                .stream().findFirst().orElse(new Home(0, 0, new HomeLayout(List.of()), null));
    }

    List<String> affected(Set<String> keys) {
        if (keys.isEmpty()) {
            return List.of();
        }
        return JdbcClient.create(jdbc).sql("""
            SELECT report.report_key FROM t_sys_report report JOIN t_sys_report_version release
              ON release.report_id=report.id AND release.published_version=report.published_version
             WHERE release.source_key IN (:keys) ORDER BY report.report_key
            """).param("keys", keys).query(String.class).list();
    }

    /** 仅锁请求涉及的发布指针。应用、领域的共享锁由源单按统一顺序获取，避免在锁源单前持有应用锁。 */
    List<Published<ReportDefinition>> runtime(String application, Set<String> keys) {
        String[] parts = ReportChecks.parts(application);
        return JdbcClient.create(jdbc).sql("""
            SELECT selected.published_version,release.definition
              FROM (
                SELECT report.id,report.published_version
                  FROM t_sys_report report
                 WHERE report.report_key IN (:keys) AND EXISTS (
                    SELECT 1 FROM t_sys_feature feature
                      JOIN t_sys_app app ON app.id=feature.app_id AND app.enabled
                      JOIN t_sys_domain domain ON domain.id=app.domain_id AND domain.enabled
                     WHERE feature.id=report.feature_id AND feature.feature_key=replace(report.report_key,'.','/')
                       AND domain.number=:domain AND app.number=:app
                 )
                 ORDER BY report.report_key FOR SHARE
              ) selected JOIN t_sys_report_version release
                ON release.report_id=selected.id AND release.published_version=selected.published_version
            """).param("domain", parts[0]).param("app", parts[1]).param("keys", keys)
                .query((row, index) -> new Published<>(row.getInt(1), json.readValue(row.getString(2), ReportDefinition.class), false)).list();
    }

    HomeLayout publishedHome(String application) {
        return jdbc.query("""
            SELECT release.definition FROM (
                SELECT application,published_version FROM t_sys_app_home WHERE application=? FOR SHARE
            ) selected JOIN t_sys_app_home_version release
              ON release.application=selected.application AND release.published_version=selected.published_version
            """, (row, index) -> json.readValue(row.getString(1), HomeLayout.class), application).stream().findFirst().orElse(new HomeLayout(List.of()));
    }
}
