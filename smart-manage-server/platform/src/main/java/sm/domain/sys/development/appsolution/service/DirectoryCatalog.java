package sm.domain.sys.development.appsolution.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appsolution.service.SolutionDirectory.Application;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Menu;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 按应用查询可移植的页面。外链和随代码部署的内部页面只在本地维护。 */
@Component
@RequiredArgsConstructor
class DirectoryCatalog {
    private final JdbcTemplate jdbc;

    record Target(long domainId, Long appId, int version, boolean enabled, String lineage, Application attributes) {
    }

    record Local(long id, int version, Menu entry) {
    }

    record Binding(long featureId, long permissionId, int publishedVersion, boolean visible, String action) {
        boolean matches(Menu menu) {
            return menu.permission().equals(menu.objectKey().replace('.', ':') + ":" + action);
        }
    }

    Target target(String application, boolean lock) {
        var parts = application.split("\\.");
        var domains = jdbc.queryForList("SELECT id FROM t_sys_domain WHERE enabled AND number=?" + (lock ? " FOR SHARE" : ""), Long.class, parts[0]);
        check(domains.size() == 1, "需先启用目标领域 " + parts[0]);
        long domain = domains.getFirst();
        return jdbc.query("""
            SELECT app.id,app.domain_id,app.version,app.enabled,app.number,app.name,app.icon,app.icon_color,
                   COALESCE(app.seq,99) AS seq,app.description,
                   (SELECT lineage FROM t_sys_app_development WHERE app_id=app.id) AS lineage
              FROM t_sys_app app WHERE app.number=?
            """ + (lock ? " FOR UPDATE" : ""), (row, index) -> {
            check(row.getLong("domain_id") == domain, "同编码应用已归属于其他领域");
            var attrs = new Application(row.getString("number"), row.getString("name"), row.getString("icon"),
                    row.getString("icon_color"), row.getInt("seq"), row.getString("description"));
            return new Target(domain, row.getLong("id"), row.getInt("version"), row.getBoolean("enabled"), row.getString("lineage"), attrs);
        }, parts[1]).stream().findFirst().orElse(new Target(domain, null, 0, false, null, null));
    }

    Map<String, Local> menus(long appId, boolean lock) {
        // 按主键顺序只锁本应用的菜单行，外层关联的父级、权限和功能不参与加锁。
        return jdbc.query("""
            SELECT menu.id,menu.version,menu.number,menu.name,menu.level,menu.icon,menu.description,COALESCE(menu.sort,99) AS sort,
                   menu.enabled,parent.number AS parent,page.object_key,permission.number AS permission
              FROM (SELECT id,version,number,name,level,icon,description,sort,enabled,permission_id,parent_id,
                           app_id,feature_id,target_type,component,path
                      FROM t_sys_menu WHERE app_id=?%s) menu
              JOIN t_sys_permission permission ON permission.id=menu.permission_id
              LEFT JOIN t_sys_menu parent ON parent.id=menu.parent_id AND parent.app_id=menu.app_id
              LEFT JOIN t_sys_feature feature ON feature.id=menu.feature_id AND feature.app_id=menu.app_id
              LEFT JOIN v_sys_published_page page ON page.feature_id=feature.id
                    AND menu.target_type='INTERNAL_PAGE' AND menu.component=feature.feature_key AND menu.path='/'||feature.feature_key
             ORDER BY menu.id
            """.formatted(lock ? " ORDER BY id FOR UPDATE" : ""), (row, index) -> {
            var key = row.getString("object_key");
            Menu entry = null;
            if (row.getInt("level") == 0 || key != null) {
                entry = new Menu(row.getString("number"), row.getString("name"), row.getString("parent"),
                        key, row.getString("permission"), row.getString("icon"), row.getString("description"),
                        row.getInt("sort"), row.getBoolean("enabled"));
            }
            return Map.entry(row.getString("number"), new Local(row.getLong("id"), row.getInt("version"), entry));
        }, appId).stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (left, right) -> {
            throw new IllegalStateException("应用目录编码重复");
        }, LinkedHashMap::new));
    }

    SolutionDirectory export(Target target, boolean lock, Set<String> previous, Set<String> pages) {
        check(target.appId() != null, "来源应用不存在");
        List<Menu> entries = menus(target.appId(), lock).values().stream().map(Local::entry)
                .filter(java.util.Objects::nonNull)
                // 其他方案发布对象时会自行登记同编码的默认入口，不能随本方案接管。另设的页面别名仍可显式引用包外对象。
                .filter(menu -> menu.group() || previous.contains(menu.number()) || pages.contains(menu.objectKey())
                        || !menu.objectKey().endsWith("." + menu.number()))
                .sorted(java.util.Comparator.comparing(Menu::number)).toList();
        // 非标准入口权限不能随目录自动改绑。先保留别名再核对，避免在查询中过滤后无提示地丢失入口。
        var bindings = bindings(target.appId());
        for (var entry : entries) {
            if (!entry.group()) {
                var binding = bindings.get(entry.objectKey());
                check(binding != null && binding.matches(entry), "菜单 " + entry.number() + " 的入口权限与来源发布页面不匹配：" + entry.objectKey());
            }
        }
        Set<String> used = entries.stream().filter(item -> !item.group()).map(Menu::parent).collect(Collectors.toSet());
        // 入口移走后原分组仍属已交付的目录，保留身份和可能存在的目标本地子页。
        return new SolutionDirectory(target.attributes(), entries.stream().filter(menu -> !menu.group() || used.contains(menu.number()) || previous.contains(menu.number())).toList());
    }

    Map<String, Binding> bindings(long appId) {
        return jdbc.query("""
            SELECT page.object_key,feature.id,permission.id,page.published_version,feature.visible,page.action FROM t_sys_feature feature
              JOIN v_sys_published_page page ON page.feature_id=feature.id
              JOIN t_sys_permission permission ON permission.feature_id=feature.id
                  AND permission.number=replace(page.object_key,'.',':')||':'||page.action
             WHERE feature.app_id=? AND feature.feature_key=replace(page.object_key,'.','/')
            """, (row, index) -> Map.entry(row.getString(1), new Binding(row.getLong(2), row.getLong(3), row.getInt(4), row.getBoolean(5), row.getString(6))), appId)
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    Map<String, Long> groupPermissions(SolutionDirectory directory, Long appId) {
        var numbers = directory.menus().stream().filter(Menu::group).map(Menu::permission).distinct().toArray(String[]::new);
        return jdbc.query("SELECT number,id,app_id FROM t_sys_permission WHERE number=ANY(?) ORDER BY number", (row, index) -> {
            check(appId != null && appId == row.getLong("app_id"), "菜单分组权限编码已由其他应用或功能占用：" + row.getString(1));
            return Map.entry(row.getString(1), row.getLong(2));
        }, (Object) numbers).stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
