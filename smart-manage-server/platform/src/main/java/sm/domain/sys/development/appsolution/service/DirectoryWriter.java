package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.menu.service.MenuArrangementService;
import sm.domain.sys.base.permission.service.PermissionRegistrationService;
import sm.domain.sys.development.appsolution.service.DirectoryInstallation.Plan;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

/** 单据发布器注册默认菜单，等所有对象发布后才按业务编码补齐分组并应用确认过的导航。 */
@Component
@RequiredArgsConstructor
class DirectoryWriter {
    private final DirectoryCatalog catalog;
    private final DirectoryLedger ledger;
    private final AppDevelopmentService development;
    private final MenuArrangementService arrangement;
    private final PermissionRegistrationService permissions;

    long begin(Manifest manifest, Plan plan) {
        ledger.claim(manifest.application(), manifest.lineage());
        return begin(plan.result().application(), plan.target(), plan.view().create(), manifest.lineage());
    }

    long createIndependent(SolutionDirectory directory, DirectoryCatalog.Target target) {
        check(target.appId() == null, "目标应用已经存在");
        return begin(directory.application(), target, true, null);
    }

    private long begin(SolutionDirectory.Application attrs, DirectoryCatalog.Target target, boolean create, String lineage) {
        var form = new AppSaveForm();
        form.setNumber(attrs.number());
        form.setName(attrs.name());
        form.setIcon(attrs.icon());
        form.setIconColor(attrs.iconColor());
        form.setSeq(attrs.seq());
        form.setDescription(attrs.description());
        form.setDomainId(target.domainId());
        if (create) {
            return development.create(form, lineage);
        }
        if (!target.attributes().equals(attrs)) {
            form.setId(target.appId());
            form.setVersion(target.version());
            development.update(form);
        }
        return target.appId();
    }

    DirectoryLedger.Installed finish(Manifest manifest, Plan plan, long appId) {
        return write(manifest.application(), plan.result(), appId, plan.permissions(), plan.view().activate());
    }

    void copyMenus(String application, SolutionDirectory result, long appId) {
        write(application, result, appId, Map.of(), false);
    }

    private DirectoryLedger.Installed write(String application, SolutionDirectory result, long appId, Map<String, Long> existingGroups, boolean activate) {
        var existing = catalog.menus(appId, true);
        var bindings = catalog.bindings(appId);
        // 已确认复用的分组权限交给菜单写入器按原 ID 加锁复核。期间被删除时不能改为新建同编码权限。
        Map<String, Long> groups = new HashMap<>(existingGroups);
        var forms = new ArrayList<MenuSaveForm>();
        var parents = new LinkedHashMap<String, String>();
        var enabled = new LinkedHashMap<String, Boolean>();
        for (var menu : result.menus()) {
            var row = existing.get(menu.number());
            if (row != null && menu.equals(row.entry())) {
                continue;
            }
            var form = new MenuSaveForm();
            form.setAppId(appId);
            form.setNumber(menu.number());
            form.setName(menu.name());
            form.setIcon(menu.icon());
            form.setDescription(menu.description());
            form.setSort(menu.sort());
            if (row != null) {
                check(row.entry() != null && menu.sameBinding(row.entry()), "菜单目标已变化：" + menu.number());
                form.setId(row.id());
                form.setVersion(row.version());
            }
            if (menu.group()) {
                form.setLevel(MenuLevelEnum.CATEGORY);
                form.setPermissionId(groups.computeIfAbsent(menu.permission(), number -> permissions.createGroupPermission(appId, number, menu.name())));
            } else {
                var binding = bindings.get(menu.objectKey());
                check(binding != null && binding.matches(menu), "菜单目标或入口权限已变化：" + menu.objectKey());
                form.setLevel(MenuLevelEnum.PAGE);
                form.setTargetType(MenuTargetTypeEnum.INTERNAL_PAGE);
                form.setComponent(menu.objectKey().replace('.', '/'));
                form.setPath("/" + form.getComponent());
                form.setFeatureId(binding.featureId());
                form.setPermissionId(binding.permissionId());
            }
            forms.add(form);
            if (menu.parent() != null) {
                parents.put(menu.number(), menu.parent());
            }
            enabled.put(menu.number(), menu.enabled());
        }
        if (!forms.isEmpty()) {
            arrangement.upsert(forms, parents, enabled);
        }
        if (activate) {
            development.activate(appId);
        }
        var actual = catalog.target(application, false);
        current(result.application().equals(actual.attributes()));
        var rows = catalog.menus(appId, false);
        var ids = new TreeMap<String, Long>();
        for (var menu : result.menus()) {
            var row = rows.get(menu.number());
            current(row != null && menu.equals(row.entry()));
            ids.put(menu.number(), row.id());
        }
        return new DirectoryLedger.Installed(result, appId, ids);
    }

}
