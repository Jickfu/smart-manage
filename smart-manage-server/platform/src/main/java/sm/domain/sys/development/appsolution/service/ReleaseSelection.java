package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import sm.domain.sys.base.app.service.AppDefaults;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Action;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Choice;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Resource;
import sm.domain.sys.development.common.DesignApplications;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 声明身份与业务映射分开。不同类别允许同码，只有单据与报表共享页面空间。 */
record ReleaseSelection(ApplicationReleaseVO view, ReleaseCatalog.Source source, Map<String, Choice> choices) {
    static ReleaseSelection of(ApplicationReleaseVO view, ReleaseCatalog.Source source) {
        var choices = new LinkedHashMap<String, Choice>();
        var targets = new HashSet<String>();
        boolean copying = view.mode() == Mode.COPY;
        SolutionChecks.application(view.target());
        check(copying != view.target().equals(view.application()), "复制须创建独立应用，协同发布须保留当前应用");
        check(view.items() != null && !view.items().isEmpty() && view.items().size() <= 100, "请选择1至100个成员");
        for (var item : view.items()) {
            check(choices.put(item.identity(), item) == null, "成员重复：" + item.key());
            var entry = source.entries().get(item.identity());
            check(entry != null, "来源成员已不存在或尚未发布：" + item.key());
            var resource = entry.resource();
            var key = item.targetKey();
            if (copying) {
                check(item.action() == Action.COPY || item.shared() && resource.master(), "仅已发布基础资料支持共享或替换");
                if (item.shared()) {
                    check(item.action() == Action.SHARE ? item.key().equals(key) : !item.key().equals(key), "请核对共享或替换资料的目标");
                    check(source.replacements().stream().anyMatch(target -> key.equals(target.key())), "请选择有效的已发布资料：" + key);
                    continue;
                }
                check(!item.key().equals(key), "复制目标需重新分配身份：" + key);
                switch (item.kind()) {
                    case BILL, REPORT, PRINT -> check(DesignApplications.pageKey(key) && key.startsWith(view.target() + "."), "页面键不属于目标应用或编码不符合规范：" + key);
                    case HOME -> check(key.equals(view.target()), "首页必须归属目标应用");
                    case RULE -> check(key.matches("[a-z][A-Za-z0-9_]{0,63}"), "转换规则编码格式错误：" + key);
                    case FLOW -> check(key.matches("[a-z][A-Za-z0-9_]{0,79}"), "流程编码格式错误：" + key);
                }
                check(item.tables().keySet().equals(resource.tables().keySet()), "请核对实体及物理表：" + item.key());
            } else {
                check(key.equals(item.key()) && item.tables().equals(resource.tables()), "本地发布不得重命名成员或改写表名：" + key);
                check(item.action() == Action.PUBLISH || item.action() == Action.REBIND, "请选择发布草稿或重绑正式版");
                check(item.kind() != Kind.FLOW || item.action() == Action.REBIND, "流程只允许重绑已发布版本");
                check(item.action() != Action.REBIND || resource.version() > 0 && !resource.changed(), "存在未发布草稿，请确认采用草稿或先处理：" + key);
            }
            check(targets.add((item.kind() == Kind.BILL || item.kind() == Kind.REPORT ? "PAGE" : item.kind().name()) + "/" + key), "目标编码重复：" + key);
        }
        check(choices.values().stream().anyMatch(item -> !item.shared()), "请至少选择一个需要创建或发布的资源");
        for (var selected : choices.values()) {
            if (selected.shared()) {
                continue;
            }
            var resource = source.entries().get(selected.identity()).resource();
            for (String dependency : resource.dependencies()) {
                String id = dependency.replaceFirst(":", "/");
                if (source.entries().containsKey(id)) {
                    check(choices.containsKey(id), resource.name() + " → " + dependency + "，请一并选择依赖或明确保留引用");
                }
            }
        }
        return new ReleaseSelection(view, source, choices);
    }

    boolean copying() {
        return view.mode() == Mode.COPY;
    }

    Resource resource(Choice item) {
        return source.entries().get(item.identity()).resource();
    }

    List<Choice> items(Kind kind) {
        return choices.values().stream().filter(item -> item.kind() == kind && !item.shared()).toList();
    }

    List<String> keys(Kind kind) {
        return items(kind).stream().map(Choice::targetKey).toList();
    }

    Map<String, String> mapping(Kind kind) {
        return choices.values().stream().filter(item -> item.kind() == kind).collect(Collectors.toMap(Choice::key, Choice::targetKey));
    }

    Set<String> lockKeys(Kind kind) {
        var keys = new TreeSet<String>();
        choices.values().stream().filter(item -> item.kind() == kind).forEach(item -> {
            keys.add(item.key());
            keys.add(item.targetKey());
        });
        return keys;
    }

    List<Choice> ordered() {
        var dependencies = new LinkedHashMap<Choice, Set<String>>();
        for (var item : items(Kind.BILL)) {
            dependencies.put(item, resource(item).dependencies().stream().map(key -> key.substring("BILL:".length())).collect(Collectors.toSet()));
        }
        return SolutionPlanner.order(dependencies, Choice::key);
    }

    SolutionDirectory directory(DirectoryCatalog directories) {
        var attrs = source.app().attributes();
        var app = new SolutionDirectory.Application(view.target().split("\\.")[1], view.name(), AppDefaults.icon(attrs.icon()), AppDefaults.iconColor(attrs.iconColor()), attrs.seq(), attrs.description());
        var menus = new ArrayList<SolutionDirectory.Menu>();
        var bindings = directories.bindings(source.app().appId());
        for (var row : new java.util.TreeMap<>(source.menus()).values()) {
            var menu = row.entry();
            if (menu == null) {
                continue;
            }
            if (menu.group()) {
                menus.add(new SolutionDirectory.Menu(menu.number(), menu.name(), null, null, view.target().replace('.', ':') + ":group:" + menu.number(),
                        menu.icon(), menu.description(), menu.sort(), menu.enabled()));
                continue;
            }
            var choice = choices.getOrDefault("REPORT/" + menu.objectKey(), choices.get("BILL/" + menu.objectKey()));
            if (choice == null || choice.shared()) {
                continue;
            }
            var binding = bindings.get(menu.objectKey());
            check(binding != null && binding.matches(menu), "菜单 " + menu.number() + " 的入口权限与来源发布页面不匹配：" + menu.objectKey());
            String page = choice.targetKey();
            String number = menu.objectKey().endsWith("." + menu.number()) ? page.substring(view.target().length() + 1) : menu.number();
            menus.add(new SolutionDirectory.Menu(number, menu.name(), menu.parent(), page, page.replace('.', ':') + (menu.report() ? ":query" : ":listPage"),
                    menu.icon(), menu.description(), menu.sort(), menu.enabled()));
        }
        var used = menus.stream().filter(menu -> !menu.group()).map(SolutionDirectory.Menu::parent).collect(Collectors.toSet());
        menus.removeIf(menu -> menu.group() && !used.contains(menu.number()));
        var result = new SolutionDirectory(app, menus);
        result.verify(view.target(), new SolutionChecks.Selection(keys(Kind.BILL), keys(Kind.RULE), List.of(), keys(Kind.REPORT)));
        return result;
    }
}
