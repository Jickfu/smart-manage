package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRowScope.Purpose;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;
import sm.system.bill.StandardBillStatus;
import sm.system.datascope.DataScope;

/** 运行列表和详情的操作提示。只使用存储层实际的组织、创建人和本人字段，写命令仍须重新锁行授权。 */
final class BillRowActions {
    private BillRowActions() {
    }

    private record Action(String name, String permission, Purpose purpose) {
        boolean available(boolean draft) {
            // 下推适用的单据状态由规则判断，入口仅检查能否在当前组织使用这张源单。
            return draft || purpose == Purpose.SOURCE;
        }
    }

    private static final List<Action> ACTIONS = List.of(
            new Action("save", "save", Purpose.SAVE), new Action("submit", "submit", Purpose.SUBMIT),
            new Action("delete", "delete", Purpose.DELETE), new Action("push", "detail", Purpose.SOURCE));

    private record Revision(long id, int version) {
    }

    private static List<Action> candidates(Access access, boolean hasDraft) {
        return ACTIONS.stream().filter(action -> action.available(hasDraft) && access.permissions().contains(action.permission())).toList();
    }

    /** 取消角色范围后，详情和列表只返回当前组织的本人创建记录，已有审批仍需按轮次限制操作。 */
    static List<String> forCreator(Access access, BillRecordVO record) {
        return candidates(access, StandardBillStatus.SAVED.getValue().equals(record.billStatus())).stream().map(Action::name).toList();
    }

    static List<BillRecordVO> attach(JdbcTemplate jdbc, UserDataScopeReader scopes, Access access, List<BillRecordVO> rows) {
        var model = access.model();
        if (model.dataPolicy() == null || rows.isEmpty()) {
            return rows;
        }
        var ids = rows.stream().map(BillRecordVO::id).distinct().toArray();
        var allowed = new HashMap<Revision, List<String>>();
        boolean hasDraft = rows.stream().anyMatch(row -> StandardBillStatus.SAVED.getValue().equals(row.billStatus()));
        var actions = candidates(access, hasDraft);
        if (!actions.isEmpty()) {
            // 同一次查询中保存与提交共用读取、保存范围。缓存只在当前用户、组织和单据类型的本批次内有效。
            var resolved = new HashMap<String, DataScope>();
            UserDataScopeReader batch = (user, org, key, action) -> resolved.computeIfAbsent(action, ignored -> scopes.resolveFor(user, org, key, action));
            var sql = new StringBuilder("SELECT id, version, bill_status");
            var args = new ArrayList<Object>();
            for (var action : actions) {
                var scope = BillRowScope.resolve(model, access.orgId(), access.userId(), batch, action.purpose());
                sql.append(", (").append(scope.condition()).append(")");
                args.addAll(scope.parameters());
            }
            sql.append(" FROM ").append(BillTableFields.table(model, model.entities().getFirst())).append(" WHERE id = ANY(?)");
            args.add(new SqlArrayValue("int8", ids));
            jdbc.query(sql.toString(), result -> {
                var revision = new Revision(result.getLong(1), result.getInt(2));
                boolean draft = StandardBillStatus.SAVED.getValue().equals(result.getString(3));
                var grants = new ArrayList<String>();
                for (int index = 0; index < actions.size(); index++) {
                    var action = actions.get(index);
                    if (action.available(draft) && result.getBoolean(index + 4)) {
                        grants.add(action.name());
                    }
                }
                allowed.put(revision, List.copyOf(grants));
            }, args.toArray());
        }
        // 分录列表可能多次出现同一张单据。并发修改导致版本不符时，旧行不再提供写操作和下推入口。
        return rows.stream().map(row -> row.withRowActions(allowed.getOrDefault(new Revision(row.id(), row.version()), List.of()))).toList();
    }
}
