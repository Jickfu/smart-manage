package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.base.role.model.form.UserEffectivePermissionForm;
import sm.domain.sys.base.role.service.AuthorizationQueryService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Choice;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billdesign.service.BillReadinessService.ObjectInfo;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowReadiness.Coverage;

/** 使用同一只读快照检查正式目录。开发中的应用按将来上线预测，检查本身不能授权、上线或启动审批。 */
@Service
@Transactional(readOnly = true, rollbackFor = Exception.class, isolation = Isolation.REPEATABLE_READ)
@RequiredArgsConstructor
class WorkspaceReadinessTxService {
    private final WorkspaceDirectory directory;
    private final WorkspaceNavigation navigation;
    private final WorkspaceAccess access;
    private final BillReadinessService bills;
    private final AuthorizationQueryService authorization;
    private final UserDataScopeReader scopes;
    private final JdbcTemplate jdbc;

    public WorkspaceReadinessVO inspect(WorkspaceReadinessForm form) {
        var menus = navigation.read(form.application(), false);
        var app = directory.catalog().stream().filter(row -> row.id() == menus.appId()).findFirst().orElseThrow();
        // 与上线检查使用同一发布范围。保留失去发布快照的异常登记，避免将其误当成未发布的草稿。
        var choices = jdbc.query("""
                SELECT design.object_key,coalesce(release.name,design.name),design.id
                FROM t_sys_bill_design design LEFT JOIN t_sys_bill_release release ON release.design_id=design.id AND release.published_version=design.published_version
                WHERE starts_with(design.object_key,?) AND design.published_version>0 ORDER BY design.object_key
                """, (row, index) -> new Choice(row.getString(1), row.getString(2), row.getString(3)), form.application() + ".");
        var selected = choices.stream().filter(item -> form.objectKey() == null || form.objectKey().equals(item.key())).toList();
        if (form.objectKey() != null && selected.isEmpty() || form.scenario() != Scenario.CONFIG && form.objectKey() == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请从当前应用中选择要检查的业务对象");
        }
        var subject = subject(form);
        var items = new ArrayList<Item>();
        boolean forecast = !app.enabled() && !app.launched();
        items.add(new Item(app.enabled() ? "PASS" : forecast ? "REVIEW" : "BLOCK", "应用状态", app.appName(), form.application(),
                app.enabled() ? "应用已上线" : forecast ? "开发中，按当前正式配置预测上线后的可用性" : "应用已下线，业务入口不可用", "APP"));
        if (menus.draft() != null) {
            items.add(new Item("REVIEW", "菜单草稿", app.appName(), form.application(), "存在未应用的菜单草稿，本次按正式菜单检查", "MENU"));
        }
        if (subject != null) {
            items.add(new Item(subject.active() ? "PASS" : "BLOCK", "任职", app.appName(), form.application(),
                    subject.active() ? subject.name() : "账号或任职组织已停用或封存", "USER"));
        }
        if (selected.isEmpty()) {
            items.add(new Item("REVIEW", "对象登记", app.appName(), form.application(), "当前应用没有已发布的设计对象，代码单据按所属模块单独核对", "RESOURCES"));
        }
        var tree = menus.live().stream().collect(Collectors.toMap(menu -> menu.menu().getNumber(), item -> item));
        // 与应用上线条件一致。仅有草稿或代码页面的应用也必须有正式可用的入口。
        var pages = menus.live().stream().filter(menu -> enabledPage(tree, menu)).toList();
        if (app.managed() && pages.isEmpty()) {
            items.add(new Item("BLOCK", "应用入口", app.appName(), form.application(), "请在菜单编排中启用至少一个页面及其所属分组", "MENU"));
        }
        for (var object : selected) {
            var report = new Report(object, items);
            checkMenu(tree, pages, report, subject);
            inspectObject(report, form.scenario(), subject);
        }
        if (form.scenario() != Scenario.CONFIG && !selected.isEmpty() && subject == null) {
            new Report(selected.getFirst(), items).review("人员权限", "请选择人员和任职组织核对授权与范围", "USER");
        }
        return new WorkspaceReadinessVO(forecast, subject == null ? null : subject.name(), choices, items);
    }

    private ReadinessSubject subject(WorkspaceReadinessForm form) {
        if ((form.userId() == null) != (form.orgId() == null) || form.scenario() == Scenario.CONFIG && form.userId() != null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "人员检查需同时选择业务场景、人员和任职组织");
        }
        if (form.userId() == null) {
            return null;
        }

        var request = new UserEffectivePermissionForm();
        request.setUserId(form.userId());
        request.setOrgId(form.orgId());
        return ReadinessSubject.from(form.userId(), authorization.effectivePermissions(request));
    }

    private static boolean enabledPage(Map<String, WorkspaceMenuForm> tree, WorkspaceMenuForm page) {
        if (!page.enabled() || page.menu().getLevel() != MenuLevelEnum.PAGE) {
            return false;
        }
        if (page.parentNumber() == null) {
            return true;
        }
        var group = tree.get(page.parentNumber());
        return group != null && group.enabled() && group.menu().getLevel() == MenuLevelEnum.CATEGORY;
    }

    private static void checkMenu(Map<String, WorkspaceMenuForm> tree, List<WorkspaceMenuForm> pages, Report report, ReadinessSubject subject) {
        var component = report.object.key().replace('.', '/');
        String denied = null;
        // 同一页面可有多个入口。运行菜单支持根级页面或分组下的页面，任一整条路径可用即可。
        for (var page : pages) {
            if (!component.equals(page.menu().getComponent())) {
                continue;
            }
            var group = page.parentNumber() == null ? null : tree.get(page.parentNumber());
            if (subject != null && subject.active() && !subject.admin()) {
                if (!subject.permissionIds().contains(page.menu().getPermissionId())) {
                    denied = page.menu().getName();
                    continue;
                }
                if (group != null && !subject.permissionIds().contains(group.menu().getPermissionId())) {
                    denied = group.menu().getName();
                    continue;
                }
            }
            report.pass("菜单入口", "正式菜单及上级分组均启用", "MENU");
            return;
        }
        if (denied != null) {
            report.block("菜单授权", "无权访问菜单“" + denied + "”", "ROLE");
        } else {
            report.block("菜单入口", "正式菜单或上级分组缺失、停用或层级无效", "MENU");
        }
    }

    private void inspectObject(Report report, Scenario scenario, ReadinessSubject subject) {
        try {
            var info = bills.inspect(report.object.key());
            report.pass("发布登记", "版本 " + info.version() + "，功能、权限定义与业务引用已登记", "DESIGN");
            checkBusiness(report, info, scenario, subject);
            if (scenario == Scenario.PUSH && !info.workflow()) {
                report.block("审批下推", "未配置提交时发起审批", "DESIGN");
            } else if (info.workflow() && Set.of(Scenario.PUSH, Scenario.SUBMIT, Scenario.CONFIG).contains(scenario)) {
                checkFlow(report, info, scenario, subject);
            }
        } catch (BizException failure) {
            report.block("发布登记", failure.getMsg(), "DESIGN");
        }
    }

    private void checkBusiness(Report report, ObjectInfo info, Scenario scenario, ReadinessSubject subject) {
        var actions = ReadinessSubject.actions(scenario);
        var disabled = actions.stream().filter(action -> !"listPage".equals(action) && !"detail".equals(action) && !info.operations().contains(action)).toList();
        if (!disabled.isEmpty()) {
            report.block("业务操作", "未启用操作 " + String.join("、", disabled), "DESIGN");
        }
        if (Set.of(Scenario.CONFIG, Scenario.CREATE, Scenario.SUBMIT, Scenario.PUSH).contains(scenario)) {
            if (info.numberReady()) {
                report.pass("编号", info.automatic() ? "自动编号规则已绑定，不消耗流水" : info.master() ? "手工编码" : "使用系统 ID", info.automatic() ? "NUMBER" : "DESIGN");
            } else {
                report.block("编号", "缺少可用的默认编号规则", "NUMBER");
            }
        }
        if (info.attachmentRequired() != null) {
            if (info.attachmentReady()) {
                report.pass("整单附件", info.attachmentRequired() ? "已登记，提交时必传" : "已登记，可选上传", "DESIGN");
            } else {
                report.block("整单附件", "附件服务或对象授权未登记", "DESIGN");
            }
        }
        // 自定义授权是可选能力。缺少它不能阻断本来允许的标准保存。
        if (scenario == Scenario.EDIT || scenario == Scenario.CONFIG) {
            for (String operation : info.operations()) {
                if (operation.startsWith("command_")) {
                    var required = List.of("listPage", "detail", "save", operation);
                    if (subject == null || !subject.active()) {
                        report.review("自定义操作", operation + " 已登记，需核对人员独立授权和暂存单保存范围", "ROLE");
                    } else if (subject.missing(info.key(), required).isEmpty()) {
                        report.pass("自定义操作", operation + " 授权来源 " + subject.sources(info.key(), required), "USER");
                    } else {
                        report.review("自定义操作", operation + " 不可用，缺少 " + String.join("、", subject.missing(info.key(), required)), "ROLE");
                    }
                }
            }
        }
        if (info.hasServerPlugins() && scenario != Scenario.READ) {
            report.review("服务插件", "绑定已校验，插件运行结果需结合实际单据核对", "PLUGINS");
        }
        if (scenario != Scenario.DELETE && (subject == null || subject.active())) {
            // 配置检查只提示当前组织的准备情况，不因一处组织缺数据就阻止应用上线。
            boolean submitting = scenario == Scenario.SUBMIT || scenario == Scenario.PUSH;
            var findings = bills.checkInputs(info, subject == null ? null : subject.orgId(),
                    subject == null || subject.admin() ? null : subject.userId(), submitting, subject != null && scenario == Scenario.CREATE);
            for (var finding : findings) {
                report.add(finding.blocked() ? "BLOCK" : "REVIEW", finding.check(), finding.reason(), finding.location());
            }
        }
        if (subject == null || !subject.active()) {
            return;
        }
        var missing = subject.missing(info.key(), actions);
        if (!missing.isEmpty()) {
            report.block("功能权限", "缺少 " + String.join("、", missing), "ROLE");
        } else {
            report.pass("功能权限", "授权来源 " + subject.sources(info.key(), actions), "USER");
        }
        for (String action : ReadinessSubject.scopes(info, scenario)) {
            checkScope(report, info, subject, action, scenario);
        }
        if (scenario != Scenario.DELETE) {
            for (var ref : info.references()) {
                if (ref.code()) {
                    report.review("资料引用", ref.name() + "的记录范围由提供方在查询时核对", "DESIGN");
                    continue;
                }
                var absent = subject.missing(ref.key(), ref.master() ? List.of("reference") : List.of("listPage", "detail"));
                if (!absent.isEmpty()) {
                    String reason = ref.name() + "缺少 " + String.join("、", absent);
                    boolean required = scenario == Scenario.SUBMIT || scenario == Scenario.PUSH ? ref.submitRequired() : ref.saveRequired();
                    if (scenario == Scenario.READ) {
                        report.review("资料引用", reason + "，可查看本单，引用名称和属性不回显", "ROLE");
                    } else if (required) {
                        report.block("资料引用", reason + "，无法填写必填引用", "ROLE");
                    } else {
                        report.review("资料引用", reason + "，实际数据含该引用时无法保存", "ROLE");
                    }
                } else {
                    report.review("资料引用", ref.name() + "具备引用权限，实际记录须符合共享、启用及过滤条件", "RESOURCES");
                }
            }
        }
    }

    private void checkScope(Report report, ObjectInfo info, ReadinessSubject subject, String action, Scenario scenario) {
        String label = switch (action) {
            case "save" -> "保存范围";
            case "submit" -> "提交范围";
            case "delete" -> "删除范围";
            default -> "读取范围";
        };
        boolean record = Set.of(Scenario.READ, Scenario.EDIT, Scenario.DELETE).contains(scenario);
        if (info.policy() == null || !info.policy().actions().contains(action)) {
            report.add(record ? "REVIEW" : "PASS", label, "当前组织且本人创建" + (record ? "，需核对实际记录" : ""), "DESIGN");
            return;
        }
        try {
            var scope = scopes.resolveFor(subject.userId(), subject.orgId(), info.key(), BillDataPolicy.scopeAction(action));
            boolean local = scope.all() || scope.orgIds().contains(subject.orgId());
            boolean other = !scope.orgIds().isEmpty();
            if (!local && !scope.selfIncluded() && !(scenario == Scenario.READ && other)) {
                report.block(label, "未匹配场景所需的角色数据范围", "ROLE");
                return;
            }
            String summary = scope.all() ? "全部组织" : (scope.selfIncluded() ? "本人" : "") + (other ? " 可访问 " + scope.orgIds().size() + " 个组织" : "");
            report.add(record && !local ? "REVIEW" : "PASS", label, summary + (record && !local ? "，需核对记录归属" : "") + ("read".equals(action) ? "" : "，写入限当前组织"), "USER");
        } catch (BizException failure) {
            report.block(label, failure.getMsg(), "ROLE");
        }
    }

    private void checkFlow(Report report, ObjectInfo info, Scenario scenario, ReadinessSubject subject) {
        try {
            // 缺少运行组件会直接阻断必审单据。检查人无权浏览方案时，仅隐藏其余诊断。
            bills.requireWorkflow();
            if (!access.allowed("FLOW", true) || !access.allowed("RULE", true)) {
                report.review("审批方案", "需具备流程和转换规则详情权限后核对", "RESOURCES");
                return;
            }
            var routing = bills.routing(info.key(), info.version(), subject == null ? null : subject.orgId());
            report.add(routing.conditional() ? "REVIEW" : "PASS", "审批方案", "可用方案 " + routing.candidates() + " 项" + (routing.conditional() ? "，启动条件依赖实际单据" : ""), "RESOURCES");
            routing.warnings().forEach(message -> report.review("审批方案", message, "RESOURCES"));
            for (String key : routing.targets()) {
                report.review("审批下推", "自动节点的实际执行取决于审批路径，目标为 " + key, "RESOURCES");
            }
            if (scenario == Scenario.PUSH) {
                checkTargets(report, routing, subject);
            }
        } catch (BizException failure) {
            report.block("审批方案", failure.getMsg(), "RESOURCES");
        }
    }

    private void checkTargets(Report report, Coverage routing, ReadinessSubject subject) {
        if (routing.targets().isEmpty()) {
            report.block("审批下推", "当前候选方案未绑定转换服务", "RESOURCES");
            return;
        }
        var allowed = new HashSet<String>();
        var checks = new ArrayList<Item>();
        for (String key : routing.targets()) {
            var items = new ArrayList<Item>();
            try {
                var target = bills.inspect(key);
                checkBusiness(new Report(new Choice(key, target.name(), null), items), target, Scenario.CREATE, subject);
            } catch (BizException failure) {
                items.add(new Item("BLOCK", "目标登记", "下推目标", key, failure.getMsg(), "DESIGN"));
            }
            if (items.stream().noneMatch(item -> "BLOCK".equals(item.status()))) {
                allowed.add(key);
            }
            checks.addAll(items);
        }
        // 互斥分支可以绕开失效目标，串行写入则必须每个目标都可用。没有实际单据时不预测哪条路径命中。
        boolean alternative = allowed.size() < routing.targets().size() && routing.writePath().test(allowed);
        for (var item : checks) {
            report.items.add(alternative && "BLOCK".equals(item.status())
                    ? new Item("REVIEW", item.check(), item.name(), item.code(), "若执行该目标将失败：" + item.reason(), item.location())
                    : item);
        }
    }

    private record Report(Choice object, List<Item> items) {
        void add(String status, String label, String reason, String location) {
            items.add(new Item(status, label, object.name(), object.key(), reason, location));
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
    }
}
