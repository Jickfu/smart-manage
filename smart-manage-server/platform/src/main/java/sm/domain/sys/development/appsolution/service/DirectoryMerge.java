package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import lombok.RequiredArgsConstructor;

import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryPlanVO.Change;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Application;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Menu;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 按业务编码合并目录属性。引用身份不可改写，展示偏好留在现场，同一归属的双向移动需要人工处理。 */
@RequiredArgsConstructor
final class DirectoryMerge {
    private final List<Change> changes;
    private final List<String> issues;

    SolutionDirectory merge(SolutionDirectory source, SolutionDirectory installed, SolutionDirectory current, SolutionDirectory incoming) {
        var app = application(source == null ? null : source.application(), installed == null ? null : installed.application(),
                current == null ? null : current.application(), incoming.application());
        Map<String, Menu> original = source == null ? Map.of() : source.byNumber();
        Map<String, Menu> baseline = installed == null ? Map.of() : installed.byNumber();
        Map<String, Menu> local = current == null ? Map.of() : current.byNumber();
        var result = new ArrayList<Menu>();
        check(incoming.byNumber().keySet().containsAll(original.keySet()), "不能移除受管菜单，请在来源环境停用入口后重新发布");
        for (var menu : incoming.menus()) {
            var key = menu.number();
            result.add(entry(original.get(key), baseline.get(key), local.get(key), menu));
        }
        return new SolutionDirectory(app, result);
    }

    private Application application(Application source, Application baseline, Application local, Application incoming) {
        var fields = new Fields(incoming.name(), incoming.number());
        if (source == null) {
            check(local == null, "目标已有同编码应用，不能自动接管");
            fields.create("应用名称", incoming.name());
            fields.create("应用图标", incoming.icon());
            fields.create("图标颜色", incoming.iconColor());
            fields.create("应用顺序", incoming.seq());
            fields.create("应用说明", incoming.description());
            return incoming;
        }
        check(local != null && baseline != null, "无法还原上次安装的应用目录");
        return new Application(incoming.number(),
                fields.pick("应用名称", source.name(), baseline.name(), local.name(), incoming.name()),
                fields.pick("应用图标", source.icon(), baseline.icon(), local.icon(), incoming.icon()),
                fields.pick("图标颜色", source.iconColor(), baseline.iconColor(), local.iconColor(), incoming.iconColor()),
                fields.pick("应用顺序", source.seq(), baseline.seq(), local.seq(), incoming.seq()),
                fields.pick("应用说明", source.description(), baseline.description(), local.description(), incoming.description()));
    }

    private Menu entry(Menu source, Menu baseline, Menu local, Menu incoming) {
        var fields = new Fields(incoming.name(), incoming.number());
        if (source == null) {
            check(local == null, "已有同编码菜单，不能自动接管：" + incoming.number());
            fields.create(incoming.group() ? "分组权限" : "页面", incoming.group() ? incoming.permission() : incoming.objectKey());
            fields.create("上级分组", incoming.parent());
            fields.create("菜单图标", incoming.icon());
            fields.create("菜单说明", incoming.description());
            fields.create("排序", incoming.sort());
            fields.create("启用", incoming.enabled());
            return incoming;
        }
        check(baseline != null && local != null, "已安装菜单缺失：" + incoming.number());
        check(baseline.sameBinding(local) && source.sameBinding(incoming), "受管菜单的对象或入口权限发生变化：" + incoming.number());
        return new Menu(incoming.number(),
                fields.pick("菜单名称", source.name(), baseline.name(), local.name(), incoming.name()),
                fields.pick("上级分组", source.parent(), baseline.parent(), local.parent(), incoming.parent(), true),
                incoming.objectKey(), incoming.permission(),
                fields.pick("菜单图标", source.icon(), baseline.icon(), local.icon(), incoming.icon()),
                fields.pick("菜单说明", source.description(), baseline.description(), local.description(), incoming.description()),
                fields.pick("排序", source.sort(), baseline.sort(), local.sort(), incoming.sort()),
                fields.pick("启用", source.enabled(), baseline.enabled(), local.enabled(), incoming.enabled()));
    }

    @RequiredArgsConstructor
    private final class Fields {
        private final String name;
        private final String number;

        private void create(String property, Object value) {
            if (value == null) {
                return;
            }
            changes.add(new Change(name, number, property, null, null, null, display(value), display(value), "新增"));
        }

        private <T> T pick(String property, T source, T baseline, T local, T incoming) {
            return pick(property, source, baseline, local, incoming, false);
        }

        private <T> T pick(String property, T source, T baseline, T local, T incoming, boolean rejectConflicts) {
            // 与上次来源比较，保留历史覆盖，目标手工还原到来源值后才恢复随源更新。
            boolean override = !Objects.equals(source, local);
            boolean upstream = !Objects.equals(source, incoming);
            if (!upstream && !override) {
                return local;
            }
            boolean keep = override && !Objects.equals(local, incoming);
            boolean conflict = rejectConflicts && upstream && keep;
            if (conflict) {
                issues.add("菜单 " + number + " 在来源和目标均修改了上级分组，请先核对归属");
            }
            T value = keep ? local : incoming;
            String label = conflict ? "归属冲突" : keep ? "保留现场" : Objects.equals(local, incoming) ? "已一致" : "更新";
            changes.add(new Change(name, number, property, display(source), display(baseline), display(local), display(incoming), display(value), label));
            return value;
        }

        private static String display(Object value) {
            if (value instanceof Boolean enabled) {
                return enabled ? "是" : "否";
            }
            return Objects.toString(value, null);
        }
    }
}
