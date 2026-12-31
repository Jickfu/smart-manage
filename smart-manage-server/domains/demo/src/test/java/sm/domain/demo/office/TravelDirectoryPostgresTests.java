package sm.domain.demo.office;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.menu.contract.MenuOwnership;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.menu.service.MenuArrangementService;
import sm.domain.sys.base.menu.service.MenuService;
import sm.domain.sys.base.permission.service.PermissionRegistrationService;
import sm.domain.sys.base.permission.service.PermissionService;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 从已有差旅样板派生独立应用。来源和目标各自回滚，两端只通过 ZIP 传递声明。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelDirectoryPostgresTests extends TravelSolutionFixture {
    private static final String APP = "demo.travel_lab";
    private static final String BILL = APP + ".travel_standard";
    private static final String TABLE = "t_demo_lab_standard";

    private long createApplication() {
        var form = new AppSaveForm();
        form.setDomainId(jdbc.queryForObject("SELECT id FROM t_sys_domain WHERE number='demo'", Long.class));
        form.setName("差旅验证");
        form.setNumber("travel_lab");
        return context.getBean(AppDevelopmentService.class).create(form, null);
    }

    private List<String> source() {
        return database.transaction.execute(status -> {
            status.setRollbackOnly();
            long appId = createApplication();
            try {
                publishDesign(Files.readString(Path.of("docs", "office", "master-data", "travel_standard.bill.json"))
                        .replace("demo.office.travel_standard", BILL).replace("t_demo_travel_standard", TABLE), false);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            var service = context.getBean(AppSolutionService.class);
            var saved = service.save(new SolutionSaveForm(null, null, "travel_directory", "差旅验证方案", APP, List.of(BILL), List.of(), List.of()));
            var versions = Map.of("BILL:" + BILL, 1);
            assertThat(saved.directory().digest()).as(saved.directory().issue()).isNotBlank();
            var first = service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "目录初始化", versions, saved.directory().digest()));
            assertThat(first.directory().owned()).isTrue();
            var arrangement = context.getBean(MenuArrangementService.class);
            var page = arrangement.snapshot(appId, true).getFirst().menu();
            page.setName("标准维护");
            var group = new MenuSaveForm();
            group.setAppId(appId);
            group.setNumber("standards");
            group.setName("标准管理");
            group.setLevel(MenuLevelEnum.CATEGORY);
            group.setPermissionId(context.getBean(PermissionRegistrationService.class).createGroupPermission(appId, "demo:travel_lab:standards", "标准管理"));
            arrangement.upsert(List.of(group, page), Map.of(page.getNumber(), group.getNumber()), Map.of("standards", true, "travel_standard", true));
            // 后续独立资源包有自己的默认入口，不能让目录包被迫接管，也不能成为无关升级的前置条件。
            try {
                publishDesign(Files.readString(Path.of("docs", "office", "master-data", "project_category.bill.json"))
                        .replace("demo.office.", APP + ".").replace("t_demo_", "t_demo_lab_"), false);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            var latest = service.detail(new SolutionIdForm(saved.id()));
            assertThat(latest.directory().menus()).extracting(item -> item.number()).containsExactlyInAnyOrder("standards", "travel_standard");
            assertThat(latest.directory().digest()).as(latest.directory().issue()).isNotBlank().isNotEqualTo(first.directory().digest());
            service.publish(new SolutionPublishForm(first.id(), first.version(), "1.1.0", "编排入口", versions, latest.directory().digest()));
            return List.of("1.0.0", "1.1.0").stream().map(version -> Base64.getEncoder().encodeToString(
                    service.download(new SolutionDownloadForm(saved.id(), version)).content())).toList();
        });
    }

    private SolutionPlanVO plan(String content) {
        return context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
    }

    private SolutionPlanVO install(String content, String expected) {
        var plan = plan(content);
        assertThat(plan.issues()).isEmpty();
        assertThat(plan.directory().activate()).isFalse();
        var request = new SolutionInstallForm(content, plan.planId(), UUID.randomUUID().toString(), plan.directory().create());
        var service = context.getBean(SolutionInstallService.class);
        var result = service.install(request);
        assertThat(result.status()).as(result.message()).isEqualTo(expected);
        assertThat(service.install(request)).isEqualTo(result);
        return plan;
    }

    @Test
    void packageCreatesOfflineApplicationThenMergesMenusByStableNumber() {
        var releases = source();
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var first = plan(releases.getFirst());
            assertThat(first.issues()).isEmpty();
            assertThat(first.directory().create()).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_app WHERE number='travel_lab'", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT to_regclass(?)::text", String.class, TABLE)).isNull();
            install(releases.getFirst(), "SUCCESS");
            assertThat(jdbc.queryForObject("SELECT enabled FROM t_sys_app WHERE number='travel_lab'", Boolean.class)).isFalse();
            long page = jdbc.queryForObject("SELECT id FROM t_sys_menu WHERE component='demo/travel_lab/travel_standard'", Long.class);
            long appId = jdbc.queryForObject("SELECT id FROM t_sys_app WHERE number='travel_lab'", Long.class);
            var ownership = context.getBean(MenuOwnership.class);
            assertThat(ownership.installedMenuIds(appId)).containsExactly(page);
            var arrangement = context.getBean(MenuArrangementService.class);
            var local = arrangement.snapshot(appId, true).getFirst().menu();
            local.setName("本地住宿标准");
            arrangement.upsert(List.of(local), Map.of(), Map.of(local.getNumber(), false));
            var upgrade = install(releases.getLast(), "SUCCESS");
            assertThat(ownership.installedMenuIds(appId)).contains(page).hasSize(2);
            assertThat(upgrade.directory().changes()).anyMatch(item -> "菜单名称".equals(item.property()) && "保留现场".equals(item.decision()));
            assertThat(jdbc.queryForObject("""
                SELECT EXISTS (SELECT FROM t_sys_menu page JOIN t_sys_menu parent ON page.parent_id=parent.id
                WHERE page.id=? AND page.name='本地住宿标准' AND page.enabled AND parent.number='standards')
                """, Boolean.class, page)).isTrue();
            var entries = arrangement.snapshot(appId, true);
            var moved = entries.stream().map(MenuArrangementService.Entry::menu).filter(menu -> menu.getId() == page).findFirst().orElseThrow();
            var group = entries.stream().map(MenuArrangementService.Entry::menu).filter(menu -> menu.getLevel() == MenuLevelEnum.CATEGORY).findFirst().orElseThrow();
            arrangement.upsert(List.of(moved), Map.of(), Map.of(moved.getNumber(), false));
            assertThat(jdbc.queryForObject("SELECT parent_id FROM t_sys_menu WHERE id=?", Long.class, page)).isZero();
            install(releases.getLast(), "UNCHANGED");
            assertThat(jdbc.queryForObject("SELECT enabled FROM t_sys_menu WHERE id=?", Boolean.class, page)).isFalse();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM t_sys_app_solution_directory_snapshot snapshot
                JOIN t_sys_app_solution_run run ON snapshot.request_id=run.request_id WHERE run.application=?
                """, Integer.class, APP)).isEqualTo(2);
            // 移出最后一条页面后仍须保留安装分组的原始 ID，否则后续升级无法恢复该入口。
            var management = context.getBean(MenuService.class);
            var command = new MenuCommandForm(group.getId(), group.getVersion());
            group.setPermissionId(context.getBean(PermissionRegistrationService.class).createGroupPermission(appId, "demo:travel_lab:other", "其他分组"));
            assertThat(assertThrows(BizException.class, () -> arrangement.upsert(List.of(group), Map.of(), Map.of(group.getNumber(), true))).getMsg())
                    .contains("方案安装的菜单");
            assertThat(assertThrows(BizException.class, () -> management.deleteById(command)).getMsg()).contains("方案安装的菜单");
        });
    }

    @Test
    void replacingAnUnusedGroupPermissionRequiresFreshPreflightBeforeUpgrade() {
        var releases = source();
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            install(releases.getFirst(), "SUCCESS");
            long appId = jdbc.queryForObject("SELECT id FROM t_sys_app WHERE number='travel_lab'", Long.class);
            var registration = context.getBean(PermissionRegistrationService.class);
            String number = "demo:travel_lab:standards";
            long previous = registration.createGroupPermission(appId, number, "标准管理");
            var preview = plan(releases.getLast());
            assertThat(preview.issues()).isEmpty();
            context.getBean(PermissionService.class).deleteById(previous);
            long replacement = registration.createGroupPermission(appId, number, "标准管理");
            var request = new SolutionInstallForm(releases.getLast(), preview.planId(), UUID.randomUUID().toString());
            var service = context.getBean(SolutionInstallService.class);
            var failure = service.install(request);
            assertThat(failure.status()).isEqualTo("FAILED");
            assertThat(failure.message()).contains("重新预检");
            assertThat(service.install(request)).isEqualTo(failure);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_menu WHERE app_id=? AND number='standards'", Integer.class, appId)).isZero();
            var latest = install(releases.getLast(), "SUCCESS");
            assertThat(latest.planId()).isNotEqualTo(preview.planId());
            assertThat(jdbc.queryForObject("SELECT permission_id FROM t_sys_menu WHERE app_id=? AND number='standards'", Long.class, appId)).isEqualTo(replacement);
        });
    }

    @Test
    void rejectsUnmanagedApplicationAndNeverCreatesWithoutConfirmation() {
        var content = source().getFirst();
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            createApplication();
            assertThat(plan(content).issues()).anyMatch(item -> item.contains("不能自动接管"));
        });
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var preview = plan(content);
            var result = context.getBean(SolutionInstallService.class).install(new SolutionInstallForm(content,
                    preview.planId(), UUID.randomUUID().toString()));
            assertThat(result.status()).isEqualTo("FAILED");
            assertThat(result.message()).contains("确认首次创建");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_app WHERE number='travel_lab'", Integer.class)).isZero();
        });
    }
}
