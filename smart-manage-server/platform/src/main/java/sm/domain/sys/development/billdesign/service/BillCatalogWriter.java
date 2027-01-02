package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.model.form.BillActionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.common.DesignApplications;
import sm.domain.sys.development.common.PublishedPages;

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
                : List.of("listPage", "detail", "save", "submit", "delete", "import", "export", "print");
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

    void checkPendingApplication(String key, String application) {
        BillChecks.parts(key);
        PublishedPages.checkPendingApplication(jdbc, key, application);
    }

    void checkNew(String key, Long appId) {
        BillChecks.parts(key);
        PublishedPages.checkNew(jdbc, key, appId);
        // 未发布的报表也占用资源编码。两类首次保存共用同一把编码锁。
        check(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT FROM t_sys_report WHERE report_key=?)", Boolean.class, key)),
                "页面编码已被报表占用：" + key);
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
        checkOwnership(installed, installed, featureId, false);
        checkFeature(installed, appId, featureId);
    }

    void checkFeature(BillDefinitionForm installed, long appId, long featureId) {
        var permissions = PublishedPages.verify(jdbc, installed.objectKey(), appId, featureId);
        String prefix = installed.objectKey().replace('.', ':') + ":";
        for (String action : actions(installed)) {
            check(permissions.contains(prefix + action), "已发布单据缺少操作权限定义：" + prefix + action);
        }
        for (var command : BillActions.custom(installed)) {
            check(permissions.contains(prefix + command.permission()), "已发布单据缺少自定义操作权限：" + command.name());
        }
    }

    /** 改名前先验证旧表归属，避免缺失、转属的目录行在读取存量业务数据后才被发现。 */
    void checkOwnership(BillDefinitionForm installed, BillDefinitionForm model, Long featureId, boolean lock) {
        var previous = installed == null ? List.<DataObject>of() : dataObjects(installed);
        var names = new TreeSet<String>();
        previous.forEach(binding -> names.add(binding.tableName()));
        dataObjects(model).forEach(binding -> names.add(binding.tableName()));
        var registered = new HashMap<String, String>();
        String sql = """
                SELECT object_name,feature_id,object_type,object_role
                FROM t_sys_feature_data_object WHERE schema_name='public' AND object_name=ANY(?) ORDER BY object_name
                """;
        jdbc.query(sql + (lock ? " FOR UPDATE" : ""), row -> {
            String name = row.getString(1);
            check(Objects.equals(featureId, row.getLong(2)), "表名已登记在其他功能下：" + name);
            check("TABLE".equals(row.getString(3)), "数据对象登记类型与物理表不符：" + name);
            registered.put(name, row.getString(4));
        }, new SqlArrayValue("varchar", names.toArray()));
        for (var binding : previous) {
            check(binding.role().equals(registered.remove(binding.tableName())), "已安装表缺少原有目录登记：" + binding.tableName());
        }
        check(registered.isEmpty(), "目标表名已有目录登记，请先核对归属");
    }

    long register(BillDefinitionForm model, long appId, Long previous, BillDefinitionForm installed, long actor) {
        var labels = new LinkedHashMap<String, String>();
        actions(model).forEach(action -> labels.put(action, "print".equals(action) ? "打印" : ACTIONS.get(action)));
        long featureId = PublishedPages.registerBill(jdbc, model.objectKey(), model.name(), appId, previous,
                installed == null ? null : installed.name(), actor, labels);
        updateCommands(installed, model, featureId, actor);
        // 表由实体稳定标识绑定，更名同步维护原目录行，避免遗留旧表占用或改变数据对象身份。
        if (installed != null) {
            for (var old : installed.entities()) {
                var replacement = model.entities().stream().filter(section -> section.id().equals(old.id())).findFirst().orElseThrow();
                if (!old.tableName().equals(replacement.tableName())) {
                    renameObject(featureId, old.tableName(), replacement.tableName());
                    if (BillTableFields.relations(old)) {
                        renameObject(featureId, BillTableFields.relationTable(old.tableName()), BillTableFields.relationTable(replacement.tableName()));
                    }
                }
            }
        }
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

    private void renameObject(long featureId, String oldName, String nextName) {
        check(jdbc.update("UPDATE t_sys_feature_data_object SET object_name=? WHERE feature_id=? AND schema_name='public' AND object_name=?",
                nextName, featureId, oldName) == 1, "原表目录登记已变化，请重新核对");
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
                check(Objects.equals(previous.handler(), command.handler()) && Objects.equals(previous.bindings(), command.bindings())
                        && Objects.equals(previous.steps(), command.steps()) && Objects.equals(previous.batchMode(), command.batchMode())
                        && Objects.equals(previous.notifyAfterCommit(), command.notifyAfterCommit()), "已发布操作的处理器与参数不能改绑，请使用新编码：" + command.name());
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
}
