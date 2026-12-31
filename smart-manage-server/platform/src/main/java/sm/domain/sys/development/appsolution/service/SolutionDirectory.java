package sm.domain.sys.development.appsolution.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 可移植的应用目录。内部页面只保存所属对象键，目标路径、组件、权限关系均由目标发布器提供。 */
record SolutionDirectory(Application application, List<Menu> menus) {
    record Application(String number, String name, String icon, String iconColor, int seq, String description) {
    }

    record Menu(String number, String name, String parent, String objectKey, String permission, String icon, String description, int sort, boolean enabled) {
        boolean group() {
            return objectKey == null;
        }

        boolean sameBinding(Menu other) {
            return java.util.Objects.equals(objectKey, other.objectKey) && permission.equals(other.permission);
        }
    }

    Map<String, Menu> byNumber() {
        return menus.stream().collect(Collectors.toMap(Menu::number, Function.identity()));
    }

    boolean hasEntry() {
        var entries = byNumber();
        return menus.stream().anyMatch(item -> !item.group() && item.enabled()
                && (item.parent() == null || entries.get(item.parent()).enabled()));
    }

    void verify(String key, List<String> bills) {
        check(application != null && key.split("\\.")[1].equals(application.number()) && !List.of("home", "apps").contains(application.number())
                && text(application.name(), 255) && text(application.icon(), 255) && text(application.iconColor(), 32)
                && optional(application.description(), 255), "应用目录信息无效");
        check(menus != null && !menus.isEmpty() && menus.size() <= 1000, "应用目录需包含 1 至 1000 个菜单");
        var codes = new HashSet<String>();
        var groups = new HashSet<String>();
        var reserved = bills.stream().map(bill -> bill.replace('.', ':') + ":").toList();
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
                check(item.objectKey().startsWith(key + ".") && item.objectKey().substring(key.length() + 1).matches("[a-z][a-z0-9_]{0,29}")
                        && item.permission().equals(item.objectKey().replace('.', ':') + ":listPage"), "菜单必须使用同应用的已发布对象及列表权限：" + item.number());
            }
        }
        var entries = byNumber();
        for (Menu item : menus) {
            check(item.parent() == null || groups.contains(item.parent()), "菜单的上级分组不存在：" + item.number());
        }
        for (String bill : bills) {
            var item = entries.get(bill.substring(key.length() + 1));
            check(item != null && bill.equals(item.objectKey()), "目录必须保留已选择对象的默认入口：" + bill);
        }
    }

    private static boolean text(String value, int max) {
        return value != null && !value.isBlank() && optional(value, max);
    }

    private static boolean optional(String value, int max) {
        return value == null || value.length() <= max && value.indexOf(0) < 0;
    }
}
