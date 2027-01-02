package sm.domain.sys.development.common;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.springframework.jdbc.core.JdbcTemplate;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 单据和报表共用发布目录。仅登记页面、系统操作和默认菜单，业务元数据与数据对象仍由各自的发布方维护。 */
public final class PublishedPages {
    private PublishedPages() {
    }

    /** 两种页面在首次保存时尚无可锁定的记录。沿用单据设计的事务锁，避免同一编码同时产生两份草稿。 */
    public static void reserve(JdbcTemplate jdbc, String key) {
        jdbc.queryForObject("SELECT pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 0))", Object.class, "bill-design:" + key);
    }

    /** 只读安装预检尚无应用 ID。正式写入按目标环境已创建的应用重新校验。 */
    public static void checkPendingApplication(JdbcTemplate jdbc, String key, String application) {
        String[] parts = parts(key);
        check(application.equals(parts[0] + "." + parts[1]) && Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT FROM t_sys_domain WHERE number=? AND enabled)
               AND NOT EXISTS (SELECT FROM t_sys_app WHERE number=?)
            """, Boolean.class, parts[0], parts[1])), "待创建应用已存在或所属领域不可用：" + application);
    }

    public static void checkNew(JdbcTemplate jdbc, String key, Long appId) {
        String feature = key.replace('.', '/');
        check(!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM t_sys_feature WHERE feature_key=?)
            OR EXISTS(SELECT 1 FROM t_sys_menu WHERE (app_id=? AND number=?) OR component=? OR component=?)
            OR EXISTS(SELECT 1 FROM t_sys_permission WHERE starts_with(number,?))
            """, Boolean.class, feature, appId, parts(key)[2], feature, feature + "/edit", key.replace('.', ':') + ":")), "页面编码已被已有功能、菜单或权限占用");
    }

    public static long registerReport(JdbcTemplate jdbc, String key, String name, long appId, Long previous, String oldName, long actor) {
        return register(jdbc, key, name, appId, previous, oldName, actor, new Page("query", "BarChartOutlined", Map.of("query", "查询", "export", "导出", "print", "打印")));
    }

    public static long registerBill(JdbcTemplate jdbc, String key, String name, long appId, Long previous, String oldName, long actor, Map<String, String> actions) {
        return register(jdbc, key, name, appId, previous, oldName, actor, new Page("listPage", "FileTextOutlined", actions));
    }

    private record Page(String entry, String icon, Map<String, String> actions) {
    }

    private static long register(JdbcTemplate jdbc, String key, String name, long appId, Long previous, String oldName, long actor, Page page) {
        String feature = key.replace('.', '/');
        if (previous == null) {
            checkNew(jdbc, key, appId);
            long featureId = IdWorker.getId();
            jdbc.update("""
                INSERT INTO t_sys_feature(id,feature_key,app_id,default_name,source,create_user,update_user,create_time,update_time)
                VALUES(?,?,?,?,'PLUGIN',?,?,now(),now())
                """, featureId, feature, appId, name, actor, actor);
            // 标准操作身份只在首次发布时登记，重发不重新创建权限或转移角色授权。
            long entry = 0;
            for (var action : page.actions().entrySet()) {
                long permissionId = IdWorker.getId();
                jdbc.update("""
                    INSERT INTO t_sys_permission(id,name,number,feature_id,source,create_user,update_user,create_time,update_time)
                    VALUES(?,?,?,?,'SYSTEM',?,?,now(),now())
                    """, permissionId, name + "-" + action.getValue(), key.replace('.', ':') + ":" + action.getKey(), featureId, actor, actor);
                if (page.entry().equals(action.getKey())) {
                    entry = permissionId;
                }
            }
            check(entry != 0, "页面缺少入口权限定义");
            jdbc.update("""
                INSERT INTO t_sys_menu(id,number,name,level,app_id,permission_id,path,component,icon,feature_id,target_type,create_user,update_user,enabled)
                VALUES(?,?,?,1,?,?,?,?,?,?,'INTERNAL_PAGE',?,?,NOT EXISTS(SELECT FROM t_sys_app_development WHERE app_id=?))
                """, IdWorker.getId(), parts(key)[2], name, appId, entry, "/" + feature, feature, page.icon(), featureId, actor, actor, appId);
            return featureId;
        }

        var versions = jdbc.queryForList("SELECT version FROM t_sys_feature WHERE id=?", Integer.class, previous);
        check(versions.size() == 1 && oldName != null, "已发布功能不存在，请检查应用归属");
        check(jdbc.update("""
            UPDATE t_sys_feature SET default_name=?,update_time=now(),update_user=?,version=version+1
            WHERE id=? AND app_id=? AND feature_key=? AND source='PLUGIN' AND version=?
            """, name, actor, previous, appId, feature, versions.getFirst()) == 1, "页面功能已改变，请刷新并检查应用归属");
        if (!name.equals(oldName)) {
            renameDefaults(jdbc, key, name, previous, oldName, actor, page.actions());
        }
        return previous;
    }

    private record Revision(long id, int version) {
    }

    private record Permission(long id, int version, String number, String name) {
    }

    /** 只更新仍沿用上次自动名称的入口和系统权限，用户改过的菜单、排序及授权保持不动。 */
    private static void renameDefaults(JdbcTemplate jdbc, String key, String name, long featureId, String oldName, long actor, Map<String, String> actions) {
        var menus = jdbc.query("""
            SELECT id,version FROM t_sys_menu
            WHERE feature_id=? AND component=? AND number=? AND name=?
            """, (row, index) -> new Revision(row.getLong(1), row.getInt(2)), featureId, key.replace('.', '/'), parts(key)[2], oldName);
        for (var menu : menus) {
            current(jdbc.update("UPDATE t_sys_menu SET name=?,update_user=?,update_time=now(),version=version+1 WHERE id=? AND version=?",
                    name, actor, menu.id(), menu.version()) == 1);
        }
        String prefix = key.replace('.', ':') + ":";
        var permissions = jdbc.query("""
            SELECT id,version,number,name FROM t_sys_permission
            WHERE feature_id=? AND source='SYSTEM' AND starts_with(number,?)
            """, (row, index) -> new Permission(row.getLong(1), row.getInt(2), row.getString(3), row.getString(4)), featureId, prefix);
        for (var permission : permissions) {
            String label = actions.get(permission.number().substring(prefix.length()));
            if (label != null && permission.name().equals(oldName + "-" + label)) {
                current(jdbc.update("UPDATE t_sys_permission SET name=?,update_user=?,update_time=now(),version=version+1 WHERE id=? AND version=?",
                        name + "-" + label, actor, permission.id(), permission.version()) == 1);
            }
        }
    }

    public static void verifyReport(JdbcTemplate jdbc, String key, long appId, long featureId) {
        var permissions = verify(jdbc, key, appId, featureId);
        check(permissions.contains(key.replace('.', ':') + ":query"), "已发布报表缺少查询权限定义：" + key);
    }

    /** 只验证稳定身份。已安装菜单的显示名称、排序、启停和角色绑定属于现场配置。 */
    public static List<String> verify(JdbcTemplate jdbc, String key, long appId, long featureId) {
        check(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM t_sys_feature a JOIN t_sys_menu b ON b.feature_id=a.id AND b.app_id=a.app_id
                    JOIN t_sys_permission c ON c.id=b.permission_id AND c.feature_id=a.id
                    WHERE a.id=? AND a.app_id=? AND a.feature_key=? AND a.source='PLUGIN'
                      AND b.component=a.feature_key AND b.path='/' || a.feature_key AND b.target_type='INTERNAL_PAGE'
                )
                """, Boolean.class, featureId, appId, key.replace('.', '/'))), "已发布页面的功能或菜单归属有变化：" + key);
        return jdbc.queryForList("SELECT number FROM t_sys_permission WHERE feature_id=? AND source='SYSTEM'", String.class, featureId);
    }

    private static String[] parts(String key) {
        var parts = key.split("\\.", -1);
        check(parts.length == 3, "页面编码需要包含领域、应用和资源编码");
        return parts;
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    private static void current(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "页面目录已变化，请刷新后重试");
        }
    }
}
