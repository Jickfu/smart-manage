package sm.domain.sys.development.report.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.common.PublishedPages;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.report.service.ReportChecks.check;

/** 开发应用按只读快照核对发布指针。失去版本记录时保留问题行，不回退到报表草稿。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class ReportReadinessService {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final ReportLines lines;
    private final sm.domain.sys.development.billdesign.service.BillObjectCatalogService catalog;

    public record Release(String key, String name, String id, Long featureId, int version, ReportDefinition definition) {
        public boolean allowed(boolean administrator, Set<String> grants) {
            return ReportChecks.allowed(key, administrator, grants);
        }
    }

    public List<Release> reports(String application) {
        return jdbc.query("""
            SELECT report.id,report.report_key,report.feature_id,report.published_version,release.name,release.definition
              FROM t_sys_report report LEFT JOIN t_sys_report_version release
                ON release.report_id=report.id AND release.published_version=report.published_version
             WHERE starts_with(report.report_key,?) AND report.published_version>0 ORDER BY report.report_key
            """, (row, index) -> {
            String definition = row.getString("definition");
            return new Release(row.getString("report_key"), definition == null ? "缺少发布版本" : row.getString("name"),
                    row.getString("id"), row.getObject("feature_id", Long.class), row.getInt("published_version"),
                    definition == null ? null : json.readValue(definition, ReportDefinition.class));
        }, application + ".");
    }

    public BillStatistics.Spec verify(long appId, Release release) {
        var model = release.definition();
        check(model != null && release.key().equals(model.reportKey()), "报表的发布快照缺失或编码不一致");
        check(release.featureId() != null, "缺少报表功能登记");
        ReportChecks.validate(model);
        PublishedPages.verifyReport(jdbc, release.key(), appId, release.featureId());
        if (model.lines() != null) {
            ReportChecks.bind(model, catalog.describe(model.objectKey()));
            lines.binding(model);
        }
        return ReportChecks.spec(model);
    }

    public void verifyCard(String application, HomeLayout.Card card, Release release) {
        var model = release == null ? null : release.definition();
        ReportChecks.layout(application, new HomeLayout(List.of(card)), model == null ? Map.of() : Map.of(release.key(), model));
    }

    public HomeLayout home(String application) {
        return jdbc.query("""
            SELECT release.definition FROM t_sys_app_home home LEFT JOIN t_sys_app_home_version release
              ON release.application=home.application AND release.published_version=home.published_version
             WHERE home.application=? AND home.published_version>0
            """, (row, index) -> {
            String definition = row.getString("definition");
            check(definition != null, "缺少已发布首页版本，请核对首页编排");
            return json.readValue(definition, HomeLayout.class);
        }, application).stream().findFirst().orElse(new HomeLayout(List.of()));
    }
}
