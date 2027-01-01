package sm.domain.sys.development.appsolution.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.common.DesignApplications;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 可移植的应用目录。内部页面只保存所属对象键，目标路径、组件、权限关系均由目标发布器提供。 */
record SolutionDirectory(Application application, List<Menu> menus) {
    record Application(String number, String name, String icon, String iconColor, int seq, String description) {
    }

    record Menu(String number, String name, String parent, String objectKey, String permission, String icon, String description, int sort, boolean enabled) {
        boolean group() {
            return objectKey == null;
        }

        boolean report() {
            return !group() && permission.endsWith(":query");
        }

        boolean sameBinding(Menu other) {
            return java.util.Objects.equals(objectKey, other.objectKey) && permission.equals(other.permission);
        }
    }

    Map<String, Menu> byNumber() {
        return menus.stream().collect(Collectors.toMap(Menu::number, Function.identity()));
    }

    /** 包外报表别名只依赖目标的发布身份，不因此取得报表归属或开放首页引用。 */
    Set<String> reportKeys() {
        return menus.stream().filter(Menu::report).map(Menu::objectKey).collect(Collectors.toSet());
    }

    boolean hasEntry() {
        var entries = byNumber();
        return menus.stream().anyMatch(item -> !item.group() && item.enabled()
                && (item.parent() == null || entries.get(item.parent()).enabled()));
    }

    void verify(String key, Selection selection) {
        check(application != null && key.split("\\.")[1].equals(application.number()) && !List.of("home", "apps").contains(application.number())
                && text(application.name(), 255) && text(application.icon(), 255) && text(application.iconColor(), 32)
                && optional(application.description(), 255), "应用目录信息无效");
        check(menus != null && !menus.isEmpty() && menus.size() <= 1000, "应用目录需包含 1 至 1000 个菜单");
        var codes = new HashSet<String>();
        var groups = new HashSet<String>();
        // 包内对象以成员类型为准。包外先核对同一对象的各别名声明一致，安装预检再核对实际发布类型。
        var actions = new HashMap<String, String>();
        selection.bills().forEach(page -> actions.put(page, ":listPage"));
        selection.reports().forEach(page -> actions.put(page, ":query"));
        var reserved = selection.pages().stream().map(page -> page.replace('.', ':') + ":").toList();
        for (Menu item : menus) {
            check(item != null && text(item.number(), 255) && item.number().matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*")
                    && codes.add(item.number()) && text(item.name(), 255) && optional(item.icon(), 255)
                    && optional(item.description(), 512) && text(item.permission(), 255)
                    && item.permission().matches("[^*,\\s]+"), "应用菜单编码、名称、图标或权限无效");
            if (item.group()) {
                check(item.parent() == null, "应用菜单分组只允许放在根级");
                // 对象发布器按前缀独占功能权限。目录与对象在同次安装创建，预检不能只查目标现有行。
                check(reserved.stream().noneMatch(item.permission()::startsWith), "应用分组不能占用包内对象的权限前缀：" + item.number());
                groups.add(item.number());
            } else {
                String action = actions.computeIfAbsent(item.objectKey(), ignored -> item.report() ? ":query" : ":listPage");
                check(item.objectKey().startsWith(key + ".") && DesignApplications.pageKey(item.objectKey())
                        && item.permission().equals(item.objectKey().replace('.', ':') + action), "菜单必须使用同应用的单据列表权限或报表查询权限：" + item.number());
                check(!item.report() || selection.reports().contains(item.objectKey()) || !item.objectKey().endsWith("." + item.number()),
                        "目录只能引用包外报表的别名，不能接管其默认入口：" + item.number());
            }
        }
        var entries = byNumber();
        for (Menu item : menus) {
            check(item.parent() == null || groups.contains(item.parent()), "菜单的上级分组不存在：" + item.number());
        }
        for (String page : selection.pages()) {
            var item = entries.get(page.substring(key.length() + 1));
            check(item != null && page.equals(item.objectKey()), "目录必须保留已选择对象的默认入口：" + page);
        }
    }

    private static boolean text(String value, int max) {
        return value != null && !value.isBlank() && optional(value, max);
    }

    private static boolean optional(String value, int max) {
        return value == null || value.length() <= max && value.indexOf(0) < 0;
    }
}
