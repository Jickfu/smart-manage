package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.model.form.BillActionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.common.DesignApplications;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 发布目录和物理表必须同一事务生效。新功能不授予任何普通角色。 */
@Component
@RequiredArgsConstructor
class BillCatalogWriter {
    private final JdbcTemplate jdbc;
    private static final Map<String, String> ACTIONS = Map.of("listPage", "列表", "detail", "详情", "save", "保存", "submit", "提交", "delete", "删除",
            "enable", "启用", "disable", "停用", "reference", "引用", "import", "导入", "export", "导出");

    private static List<String> actions(BillDefinitionForm model) {
        return model.hasMasterData()
                ? List.of("listPage", "detail", "save", "enable", "disable", "reference", "import", "export")
                : List.of("listPage", "detail", "save", "submit", "delete", "import", "export");
    }

    List<BillCatalogVO.App> apps() {
        return DesignApplications.list(jdbc).stream().map(item -> new BillCatalogVO.App(item.domain(), item.app(), item.appName())).toList();
    }

    long application(String key) {
        return application(key, true);
    }

    long application(String key, boolean lock) {
        var parts = BillChecks.parts(key);
        return DesignApplications.require(jdbc, parts[0], parts[1], lock);
    }

    /** 只读计划尚无应用 ID。目标缺失时也要核对所属领域和全局功能、权限占用，正式写入按真实应用重新预检。 */
    void checkPendingApplication(String key, String application) {
        var parts = BillChecks.parts(key);
        check(application.equals(parts[0] + "." + parts[1]) && Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT FROM t_sys_domain WHERE number=? AND enabled)
               AND NOT EXISTS (SELECT FROM t_sys_app WHERE number=?)
            """, Boolean.class, parts[0], parts[1])), "待创建应用已存在或所属领域不可用：" + application);
    }

    void checkNew(String key, Long appId) {
        var parts = BillChecks.parts(key);
        String feature = key.replace('.', '/');
        check(!jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM t_sys_feature WHERE feature_key=?)
        OR EXISTS(SELECT 1 FROM t_sys_menu WHERE (app_id=? AND number=?) OR component=? OR component=?)
        OR EXISTS(SELECT 1 FROM t_sys_permission WHERE starts_with(number,?))
        """, Boolean.class, feature, appId, parts[2], feature, feature + "/edit", key.replace('.', ':') + ":"), "单据编码已被已有功能、菜单或权限占用");
    }

    private record DataObject(String tableName, String name, String role) {
    }

    /** 仅派生的功能目录显示名受 varchar(100) 限制，按 PostgreSQL 字符数保留后缀，不改变原始实体名和表备注。 */
    private static String relationLabel(String name) {
        String suffix = "多选引用";
        int prefixLength = Math.min(name.codePointCount(0, name.length()), 100 - suffix.length());
        return name.substring(0, name.offsetByCodePoints(0, prefixLength)) + suffix;
    }

    /** 建表前的所有权检查与功能目录登记使用同一份清单，覆盖多选引用关系表。 */
    private static List<DataObject> dataObjects(BillDefinitionForm model) {
        var objects = new ArrayList<DataObject>();
        for (var entity : model.entities()) {
            objects.add(new DataObject(entity.tableName(), entity.name(), "head".equals(entity.key()) ? "PRIMARY" : "DETAIL"));
            if (BillTableFields.relations(entity)) {
                objects.add(new DataObject(BillTableFields.relationTable(entity.tableName()), relationLabel(entity.name()), "RELATION"));
            }
        }
        return objects;
    }

    /** 同版重装也要发现登记缺失。菜单排序、显示名、启停和角色分配属于目标环境，均不参与比较。 */
    void checkInstalled(BillDefinitionForm installed, long appId, long featureId) {
        String feature = installed.objectKey().replace('.', '/');
        check(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM t_sys_feature a JOIN t_sys_menu b ON b.feature_id=a.id AND b.app_id=a.app_id
                    JOIN t_sys_permission c ON c.id=b.permission_id AND c.feature_id=a.id
                    WHERE a.id=? AND a.app_id=? AND a.feature_key=? AND a.source='PLUGIN'
                      AND b.component=a.feature_key AND b.path='/' || a.feature_key AND b.target_type='INTERNAL_PAGE'
                )
                """, Boolean.class, featureId, appId, feature)), "已发布单据的功能或菜单归属有变化：" + installed.objectKey());
        var permissions = jdbc.queryForList("SELECT number FROM t_sys_permission WHERE feature_id=? AND source='SYSTEM'", String.class, featureId);
        String prefix = installed.objectKey().replace('.', ':') + ":";
        for (String action : actions(installed)) {
            check(permissions.contains(prefix + action), "已发布单据缺少操作权限定义：" + prefix + action);
        }
        for (var command : BillActions.custom(installed)) {
            check(permissions.contains(prefix + command.permission()), "已发布单据缺少自定义操作权限：" + command.name());
        }
        var existing = jdbc.query("""
                SELECT object_name,object_role FROM t_sys_feature_data_object WHERE feature_id=? AND schema_name='public'
                """, (row, index) -> Map.entry(row.getString(1), row.getString(2)), featureId);
        for (var binding : dataObjects(installed)) {
            check(existing.contains(Map.entry(binding.tableName(), binding.role())), "已安装表缺少原有目录登记：" + binding.tableName());
        }
    }

    void checkOwnership(BillDefinitionForm model, Long featureId) {
        for (var binding : dataObjects(model)) {
            check(!jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM t_sys_feature_data_object
            WHERE schema_name='public' AND object_name=? AND feature_id IS DISTINCT FROM ?)
            """, Boolean.class, binding.tableName(), featureId), "表名已登记在其他功能下：" + binding.tableName());
        }
    }

    long register(BillDefinitionForm model, long appId, Long previous, BillDefinitionForm installed, long actor) {
        String key = model.objectKey();
        String feature = key.replace('.', '/');
        long featureId = previous == null ? IdWorker.getId() : previous;
        if (previous == null) {
            checkNew(key, appId);
            jdbc.update("""
            INSERT INTO t_sys_feature(id,feature_key,app_id,default_name,source,create_user,update_user,create_time,update_time)
            VALUES(?,?,?,?,'PLUGIN',?,?,now(),now())
            """, featureId, feature, appId, model.name(), actor, actor);
            long entry = 0;
            // 预留标准操作身份。停用操作始终由运行时再次拒绝，重发时不重新创建或转移授权。
            for (var action : actions(model)) {
                long permissionId = IdWorker.getId();
                jdbc.update("""
                INSERT INTO t_sys_permission(id,name,number,feature_id,source,create_user,update_user,create_time,update_time)
                VALUES(?,?,?,?,'SYSTEM',?,?,now(),now())
                """, permissionId, model.name() + "-" + ACTIONS.get(action), key.replace('.', ':') + ":" + action, featureId, actor, actor);
                if ("listPage".equals(action)) {
                    entry = permissionId;
                }
            }
            jdbc.update("""
            INSERT INTO t_sys_menu(id,number,name,level,app_id,permission_id,path,component,icon,feature_id,target_type,create_user,update_user,enabled)
            VALUES(?,?,?,1,?,?,?,?,'FileTextOutlined',?,'INTERNAL_PAGE',?,?,NOT EXISTS(SELECT FROM t_sys_app_development WHERE app_id=?))
            """, IdWorker.getId(), BillChecks.parts(key)[2], model.name(), appId, entry, "/" + feature, feature, featureId, actor, actor, appId);
        } else {
            var versions = jdbc.queryForList("SELECT version FROM t_sys_feature WHERE id=?", Integer.class, featureId);
            check(versions.size() == 1 && installed != null, "已发布功能不存在，请检查应用归属");
            Integer expected = versions.getFirst();
            check(jdbc.update("""
            UPDATE t_sys_feature SET default_name=?,update_time=now(),update_user=?,version=version+1
            WHERE id=? AND app_id=? AND feature_key=? AND source='PLUGIN' AND version=?
            """, model.name(), actor, featureId, appId, feature, expected) == 1, "单据功能已改变，请刷新并检查应用归属");
            if (!installed.name().equals(model.name())) {
                renameDefaults(installed, model, featureId, actor);
            }
        }
        updateCommands(installed, model, featureId, actor);
        int order = 0;
        for (var entity : dataObjects(model)) {
            order++;
            int updated = jdbc.update("""
            UPDATE t_sys_feature_data_object SET display_name=?,seq=?
            WHERE feature_id=? AND schema_name='public' AND object_name=?
            """, entity.name(), order, featureId, entity.tableName());
            if (updated == 0) {
                jdbc.update("""
                INSERT INTO t_sys_feature_data_object(id,feature_id,object_name,object_role,display_name,seq)
                VALUES(?,?,?,?,?,?)
                """, IdWorker.getId(), featureId, entity.tableName(), entity.role(), entity.name(), order);
            }
        }
        return featureId;
    }

    /** 移除操作后保留权限身份。新操作不能接管旧权限，停用和恢复则沿用原授权。 */
    void checkCommands(BillDefinitionForm installed, BillDefinitionForm model) {
        var current = commandsById(installed);
        var commands = BillActions.custom(model);
        String prefix = model.objectKey().replace('.', ':') + ":";
        var added = commands.stream().filter(command -> !current.containsKey(command.id())).map(command -> prefix + command.permission()).toArray();
        // 权限号全局唯一。批量核对所有新增编码，不能只查本功能或仅查系统来源。
        Set<String> occupied = added.length == 0
                ? Set.of()
                : Set.copyOf(jdbc.queryForList(
                        "SELECT number FROM t_sys_permission WHERE number = ANY(?)", String.class, new SqlArrayValue("varchar", added)));
        for (var command : commands) {
            var previous = current.get(command.id());
            if (previous == null) {
                check(!occupied.contains(prefix + command.permission()), "操作编码已被使用或已退役：" + command.id());
            } else {
                check(Objects.equals(previous.handler(), command.handler()) && Objects.equals(previous.bindings(), command.bindings()), "已发布操作的处理器与参数不能改绑，请使用新编码：" + command.name());
            }
        }
    }

    private static Map<String, BillActionForm> commandsById(BillDefinitionForm model) {
        var commands = new HashMap<String, BillActionForm>();
        BillActions.custom(model).forEach(command -> commands.put(command.id(), command));
        return commands;
    }

    private void updateCommands(BillDefinitionForm installed, BillDefinitionForm model, long featureId, long actor) {
        var current = commandsById(installed);
        for (var item : BillActions.custom(model)) {
            var previous = current.get(item.id());
            String number = model.objectKey().replace('.', ':') + ":" + item.permission();
            String label = model.name() + "-" + item.name();
            if (previous == null) {
                jdbc.update("""
                INSERT INTO t_sys_permission(id,name,number,feature_id,source,create_user,update_user,create_time,update_time)
                VALUES(?,?,?,?,'SYSTEM',?,?,now(),now())
                """, IdWorker.getId(), label, number, featureId, actor, actor);
            } else {
                String oldLabel = installed.name() + "-" + previous.name();
                if (!label.equals(oldLabel)) {
                    jdbc.update("""
                    UPDATE t_sys_permission SET name=?,update_user=?,update_time=now(),version=version+1
                    WHERE feature_id=? AND number=? AND name=? AND source='SYSTEM'
                    """, label, actor, featureId, number, oldLabel);
                }
            }
        }
    }

    private record Revision(long id, int version) {
    }

    /** 只更新仍沿用上次自动名称的入口和系统权限，用户改过的菜单、排序及授权保持不动。 */
    private void renameDefaults(BillDefinitionForm installed, BillDefinitionForm model, long featureId, long actor) {
        var menus = jdbc.query("""
        SELECT id,version FROM t_sys_menu
        WHERE feature_id=? AND component=? AND number=? AND name=?
        """, (row, index) -> new Revision(row.getLong(1), row.getInt(2)), featureId, model.objectKey().replace('.', '/'), BillChecks.parts(model.objectKey())[2], installed.name());
        for (var menu : menus) {
            BillChecks.current(jdbc.update("UPDATE t_sys_menu SET name=?,update_user=?,update_time=now(),version=version+1 WHERE id=? AND version=?",
                    model.name(), actor, menu.id(), menu.version()) == 1);
        }
        String prefix = model.objectKey().replace('.', ':') + ":";
        var permissions = jdbc.query("""
        SELECT id,version,number,name FROM t_sys_permission
        WHERE feature_id=? AND source='SYSTEM' AND starts_with(number,?)
        """, (row, index) -> new Permission(row.getLong(1), row.getInt(2), row.getString(3), row.getString(4)), featureId, prefix);
        for (var permission : permissions) {
            String label = ACTIONS.get(permission.number().substring(prefix.length()));
            if (label != null && permission.name().equals(installed.name() + "-" + label)) {
                BillChecks.current(jdbc.update("UPDATE t_sys_permission SET name=?,update_user=?,update_time=now(),version=version+1 WHERE id=? AND version=?",
                        model.name() + "-" + label, actor, permission.id(), permission.version()) == 1);
            }
        }
    }
    private record Permission(long id, int version, String number, String name) {
    }
}
