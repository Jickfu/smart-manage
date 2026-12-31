package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 统一构造单头范围。所有条件均为受信字段与绑定参数，不能把用户输入写成 SQL。 */
record BillRowScope(String condition, List<Object> parameters, boolean canCreate) {
    enum Purpose {
        READ(false, "read"), SOURCE(true, "read"), SAVE(true, "read", "save"), SUBMIT(true, "read", "save", "submit"), DELETE(true, "read", "delete");

        private final boolean local;
        private final String[] actions;

        Purpose(boolean local, String... actions) {
            this.local = local;
            this.actions = actions;
        }

        static Purpose write(boolean submit) {
            return submit ? SUBMIT : SAVE;
        }
    }

    static BillRowScope resolve(BillDefinitionForm model, long orgId, long userId, UserDataScopeReader scopes, Purpose purpose) {
        String head = BillTableFields.table(model, model.entities().getFirst()) + ".";
        var policy = model.dataPolicy();
        String org = head + "org_id";
        var owner = BillDataPolicies.owner(model);
        String self = head + (owner == null ? "create_user" : BillTableFields.column(owner));
        var conditions = new ArrayList<String>();
        var args = new ArrayList<Object>();
        boolean creatable = true;
        // 未勾选的每一项保留原有组织和创建人限制。读取范围扩大不授予跨组织写入或转换。
        boolean original = false;
        for (String action : purpose.actions) {
            if (policy == null || !policy.actions().contains(action)) {
                original = true;
                continue;
            }
            var scope = scopes.resolveFor(userId, orgId, model.objectKey(), BillDataPolicy.scopeAction(action));
            if (scope == null || !Long.valueOf(userId).equals(scope.currentUserId())) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "未取得当前人员的数据范围");
            }
            if (scope.all()) {
                continue;
            }
            var allowed = new ArrayList<String>();
            if (scope.selfIncluded()) {
                allowed.add(self + " = ?");
                args.add(userId);
            }
            if (!scope.orgIds().isEmpty()) {
                allowed.add(org + " IN (" + String.join(",", java.util.Collections.nCopies(scope.orgIds().size(), "?")) + ")");
                args.addAll(scope.orgIds());
            }
            creatable &= scope.selfIncluded() || scope.orgIds().contains(orgId);
            conditions.add(allowed.isEmpty() ? "false" : "(" + String.join(" OR ", allowed) + ")");
        }
        if (original || purpose.local) {
            conditions.add(org + " = ?");
            args.add(orgId);
        }
        if (original) {
            conditions.add(head + "create_user = ?");
            args.add(userId);
        }
        // 协作提交的申请人可能不是创建人。即使后来取消角色范围，也要在锁单时拦截他人重提，不能等插件执行后才校验。
        if (purpose == Purpose.SUBMIT && model.workflowEnabled()) {
            conditions.add("NOT EXISTS (SELECT 1 FROM t_sys_bill_approval prior WHERE prior.object_key = ? AND prior.bill_id = "
                    + head + "id AND prior.applicant_id <> ?)");
            args.add(model.objectKey());
            args.add(userId);
        }
        return new BillRowScope(conditions.isEmpty() ? "true" : String.join(" AND ", conditions), List.copyOf(args), creatable);
    }

    String byId() {
        return " WHERE " + condition + " AND id = ?";
    }

    Object[] arguments(Object id) {
        var args = new ArrayList<>(parameters);
        args.add(id);
        return args.toArray();
    }
}
