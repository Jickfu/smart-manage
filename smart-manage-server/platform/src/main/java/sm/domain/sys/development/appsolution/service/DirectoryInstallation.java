package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryPlanVO;
import sm.domain.sys.development.appsolution.service.DirectoryCatalog.Binding;
import sm.domain.sys.development.appsolution.service.DirectoryCatalog.Local;
import sm.domain.sys.development.appsolution.service.DirectoryCatalog.Target;
import sm.domain.sys.development.appsolution.service.DirectoryLedger.History;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Menu;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 目标预检只读。整包安装时先持有归属锁、应用锁和菜单锁，再用相同的计算核对确认依据。 */
@Component
@RequiredArgsConstructor
class DirectoryInstallation {
    private final DirectoryCatalog catalog;
    private final DirectoryLedger ledger;
    private final JsonMapper json;

    record Plan(Target target, SolutionDirectory result, Map<String, Long> permissions, SolutionDirectoryPlanVO view) {
    }

    private record Evidence(Target target, Map<String, Local> local, Map<String, Long> permissions, Map<String, Binding> objects, SolutionDirectory result) {
    }

    void lock(Manifest manifest) {
        var target = catalog.target(manifest.application(), true);
        if (manifest.directory() != null && target.appId() != null) {
            catalog.menus(target.appId(), true);
        }
    }

    Plan plan(Manifest manifest, boolean same, List<String> issues) {
        var owner = ledger.owner(manifest.application());
        var target = catalog.target(manifest.application(), false);
        if (manifest.directory() == null) {
            check(!manifest.lineage().equals(owner), "不能移除已托管的应用目录");
            check(target.enabled(), "目标应用不存在或未启用");
            return null;
        }
        check(owner == null || owner.equals(manifest.lineage()), "应用目录已由其他来源管理");
        boolean create = target.appId() == null;
        var history = ledger.history(manifest.lineage());
        if (create) {
            check(owner == null && history == null, "已安装的应用目录缺失，不能重新接管");
        } else {
            check(manifest.lineage().equals(target.lineage()) && manifest.lineage().equals(owner), "目标已有同编码应用，不能自动接管");
            check(history != null && history.installed().appId() == target.appId(), "应用归属已变化或目录基线不可还原");
            check(same || !manifest.hasFlows() || target.enabled(), "目标应用已下线，请先确认上线再切换审批");
        }
        var incoming = manifest.directory();
        var bindings = create ? Map.<String, Binding>of() : catalog.bindings(target.appId());
        var selected = manifest.selection().pages();
        var local = create ? Map.<String, Local>of() : catalog.menus(target.appId(), false);
        for (var menu : incoming.menus()) {
            if (!menu.group()) {
                var targetObject = bindings.get(menu.objectKey());
                if (targetObject == null && !selected.contains(menu.objectKey())) {
                    issues.add("菜单 " + menu.number() + " 依赖目标已有的发布对象，请先安装或选入本包：" + menu.objectKey());
                } else if (targetObject != null && !targetObject.matches(menu)) {
                    issues.add("菜单 " + menu.number() + " 的入口权限与目标发布页面不匹配：" + menu.objectKey());
                } else if (targetObject != null && !targetObject.visible() && !local.containsKey(menu.number())) {
                    issues.add("菜单 " + menu.number() + " 不能新增对目标已隐藏功能的引用：" + menu.objectKey());
                }
            }
            if (history != null && !history.installed().menuIds().containsKey(menu.number())) {
                check(!local.containsKey(menu.number()), "目标已有同编码菜单，不能自动接管：" + menu.number());
            }
        }
        var permissions = Map.copyOf(catalog.groupPermissions(incoming, target.appId()));
        var changes = new ArrayList<SolutionDirectoryPlanVO.Change>();
        var merge = new DirectoryMerge(changes, issues);
        var result = create
                ? merge.merge(null, null, null, incoming)
                : merge.merge(history.source(), history.installed().directory(), current(history, target, local), incoming);
        boolean activate = create && manifest.hasFlows();
        if (activate && !result.hasEntry()) {
            issues.add("首次安装含审批的方案需要至少一个已启用的可见入口");
        }
        // 对同版复核不重放目录写入，也不重新开启曾经停用的菜单。
        var evidence = new Evidence(target, new TreeMap<>(local), new TreeMap<>(permissions), new TreeMap<>(bindings), result);
        return new Plan(target, result, permissions, new SolutionDirectoryPlanVO(create, activate, SolutionArchive.hash(json.writeValueAsBytes(evidence)), changes));
    }

    private static SolutionDirectory current(History history, Target target, Map<String, Local> rows) {
        var menus = new ArrayList<Menu>();
        for (var entry : history.installed().menuIds().entrySet()) {
            var row = rows.get(entry.getKey());
            check(row != null && row.id() == entry.getValue() && row.entry() != null, "受管入口已删除、重建或改绑：" + entry.getKey());
            menus.add(row.entry());
        }
        return new SolutionDirectory(target.attributes(), menus);
    }
}
