package sm.domain.sys.development.appsolution.service;

import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.menu.contract.MenuOwnership;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

/** 一个应用可以有多个方案，只有一个来源可以声明应用及运行入口。 */
@Component
@RequiredArgsConstructor
class DirectoryLedger implements MenuOwnership {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    record Installed(SolutionDirectory directory, long appId, Map<String, Long> menuIds) {
    }

    record History(SolutionDirectory source, Installed installed) {
    }

    @Override
    public Set<Long> installedMenuIds(Long appId) {
        // 只保护当前安装指针对应的实际落地行。来源环境和同一应用的本地菜单仍可自行维护。
        return jdbc.query("""
            SELECT snapshot.installed_definition FROM t_sys_app_development app
              JOIN t_sys_app_solution_install installed ON installed.lineage=app.lineage
              LEFT JOIN t_sys_app_solution_directory_snapshot snapshot ON snapshot.request_id=installed.request_id
             WHERE app.app_id=?
            """, (row, index) -> {
            var definition = row.getString(1);
            check(definition != null, "无法还原已安装的菜单基线，请先核对应用方案");
            var installed = json.readValue(definition, Installed.class);
            check(installed.appId() == appId, "应用归属已变化，请先核对应用方案");
            return Set.copyOf(installed.menuIds().values());
        }, appId).stream().findFirst().orElse(Set.of());
    }

    String owner(String application) {
        return jdbc.queryForList("SELECT lineage FROM t_sys_app_solution_directory WHERE application=?", String.class, application)
                .stream().findFirst().orElse(null);
    }

    void claim(String application, String lineage) {
        jdbc.update("INSERT INTO t_sys_app_solution_directory(application,lineage) VALUES(?,?) ON CONFLICT DO NOTHING", application, lineage);
        check(lineage.equals(owner(application)), "当前应用的目录已经由其他方案管理");
    }

    History history(String lineage) {
        return jdbc.query("""
            SELECT snapshot.source_definition,snapshot.installed_definition
            FROM t_sys_app_solution_install installed
            JOIN t_sys_app_solution_directory_snapshot snapshot ON snapshot.request_id=installed.request_id
            WHERE installed.lineage=?
            """, (row, index) -> new History(json.readValue(row.getString(1), SolutionDirectory.class),
                json.readValue(row.getString(2), Installed.class)), lineage).stream().findFirst().orElse(null);
    }

    void append(String requestId, SolutionDirectory source, Installed installed) {
        current(jdbc.update("""
            INSERT INTO t_sys_app_solution_directory_snapshot(request_id,source_definition,installed_definition)
            VALUES(?,?,?)
            """, requestId, json.writeValueAsString(source), json.writeValueAsString(installed)) == 1);
    }
}
