package sm.domain.sys.development.appworkspace.service;

import java.util.List;
import java.util.Set;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Choice;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.system.exception.BizException;

/** 单据和报表使用同一份人员范围说明。指标仅核对读取范围，不能代用户打开业务记录。 */
record ReadinessCheck(Choice object, List<Item> items, String path, Integer version, String binding) {
    ReadinessCheck(Choice object, List<Item> items) {
        this(object, items, null, null, null);
    }

    ReadinessCheck at(String position, int revision) {
        return new ReadinessCheck(object, items, position, revision, binding);
    }

    ReadinessCheck bind(String id) {
        return new ReadinessCheck(object, items, path, version, id);
    }

    void add(String status, String label, String reason, String location) {
        items.add(new Item(status, label, object.name(), object.key(), reason, location, path, version, binding));
    }

    void pass(String label, String reason, String location) {
        add("PASS", label, reason, location);
    }

    void block(String label, String reason, String location) {
        add("BLOCK", label, reason, location);
    }

    void review(String label, String reason, String location) {
        add("REVIEW", label, reason, location);
    }

    void permissions(String label, ReadinessSubject subject, List<String> actions) {
        if (subject == null || !subject.active()) {
            review(label, "请选择人员和有效任职组织核对 " + String.join("、", actions), "USER");
            return;
        }
        var missing = subject.missing(object.key(), actions);
        if (missing.isEmpty()) {
            pass(label, "授权来源 " + subject.sources(object.key(), actions), "USER");
        } else {
            block(label, "缺少 " + String.join("、", missing), "ROLE");
        }
    }

    void checkScope(UserDataScopeReader scopes, BillDataPolicy policy, ReadinessSubject subject, String action, Scenario scenario) {
        String label = switch (action) {
            case "save" -> "保存范围";
            case "submit" -> "提交范围";
            case "delete" -> "删除范围";
            default -> "读取范围";
        };
        boolean statistics = scenario.reportQuery() || scenario == Scenario.HOME;
        boolean lookup = Set.of(Scenario.READ, Scenario.BILL_PRINT, Scenario.MANUAL).contains(scenario);
        boolean record = statistics || lookup || Set.of(Scenario.EDIT, Scenario.DELETE, Scenario.COMMAND).contains(scenario);
        if (policy == null || !policy.actions().contains(action)) {
            add(record ? "REVIEW" : "PASS", label, "当前组织且本人创建" + (record ? "，需核对实际记录" : ""), "DESIGN");
            return;
        }
        try {
            var scope = scopes.resolveFor(subject.userId(), subject.orgId(), object.key(), BillDataPolicy.scopeAction(action));
            if (scope == null || !Long.valueOf(subject.userId()).equals(scope.currentUserId())) {
                block(label, "未取得当前人员的数据范围", "ROLE");
                return;
            }
            boolean local = scope.all() || scope.orgIds().contains(subject.orgId());
            boolean other = !scope.orgIds().isEmpty();
            if (!local && !scope.selfIncluded() && !other && statistics) {
                review(label, "未匹配单据读取范围，统计结果为空", "ROLE");
                return;
            }
            if (!local && !scope.selfIncluded() && !((lookup || statistics) && other)) {
                block(label, "未匹配场景所需的角色数据范围", "ROLE");
                return;
            }
            String summary = scope.all() ? "全部组织" : (scope.selfIncluded() ? "本人" : "") + (other ? " 可访问 " + scope.orgIds().size() + " 个组织" : "");
            add(record && !local ? "REVIEW" : "PASS", label, summary + (record && !local ? "，需核对记录归属" : "") + ("read".equals(action) ? "" : "，写入限当前组织"), "USER");
        } catch (BizException failure) {
            block(label, failure.getMsg(), "ROLE");
        }
    }
}
