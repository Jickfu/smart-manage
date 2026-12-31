package sm.domain.sys.development.appworkspace.service;

import java.util.List;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.base.app.service.AppService;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.menu.model.enums.ExternalOpenModeEnum;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.menu.service.MenuArrangementService;
import sm.domain.sys.base.menu.service.MenuService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceAppStatusForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceMenusVO;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class WorkspaceCatalogPostgresTests extends BillConversionFixture {
    private static final String APPLICATION = "sys.catalog_verify";

    @Override
    protected void registerProviders() {
    }

    @Test
    void readinessIgnoresDraftsButReportsBrokenReleasePointers() {
        try (var permissions = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var catalog = context.getBean(WorkspaceCatalogService.class);
                long id = createApp(catalog);
                jdbc.update("""
                        INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                        VALUES(-9700153,'sys.catalog_verify.help','帮助','{}',1,1)
                        """);
                var service = context.getBean(WorkspaceReadinessTxService.class);
                var form = new WorkspaceReadinessForm(APPLICATION, null, Scenario.CONFIG, null, null);
                catalog.saveMenus(save(catalog.menus(APPLICATION), entries(id)));
                assertThat(service.inspect(form).items()).anyMatch(item -> "BLOCK".equals(item.status()) && "应用入口".equals(item.check()));
                catalog.applyMenus(target(catalog.menus(APPLICATION)));
                var draft = service.inspect(form);
                assertThat(draft.objects()).isEmpty();
                assertThat(draft.items()).noneMatch(item -> "BLOCK".equals(item.status()));
                jdbc.update("UPDATE t_sys_bill_design SET published_version=1,feature_id=-9700150 WHERE id=-9700153");
                var broken = service.inspect(form);
                assertThat(broken.objects()).singleElement().satisfies(item -> assertThat(item.key()).isEqualTo("sys.catalog_verify.help"));
                assertThat(broken.items()).anyMatch(item -> "BLOCK".equals(item.status()) && item.reason().contains("缺少已发布版本"));
            });
        }
    }

    @Test
    void developmentAndRuntimeHaveIndependentEntryConditionsAndStableMenuIdentity() {
        try (var permissions = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var service = context.getBean(WorkspaceCatalogService.class);
                var base = context.getBean(AppService.class);
                long id = createApp(service);
                assertThat(context.getBean(WorkspaceGroupService.class).catalog()).anySatisfy(app -> {
                    assertThat(app.id()).isEqualTo(id);
                    assertThat(app.enabled()).isFalse();
                    assertThat(app.managed()).isTrue();
                });
                assertThatThrownBy(() -> base.getUserAppByNumber(1L, "catalog_verify")).isInstanceOf(BizException.class);
                var initial = service.menus(APPLICATION);
                service.saveMenus(save(initial, entries(id)));
                var saved = service.menus(APPLICATION);
                assertThat(saved.live()).isEmpty();
                assertThat(saved.draft()).hasSize(2);
                service.applyMenus(target(saved));
                var ready = service.menus(APPLICATION);
                assertThat(ready.draft()).isEmpty();
                var page = ready.live().stream().filter(item -> item.menu().getLevel() == MenuLevelEnum.PAGE).findFirst().orElseThrow();
                assertThat(page.parentNumber()).isEqualTo("support");
                assertThat(service.changeStatus(new WorkspaceAppStatusForm(id, 0, true))).isTrue();
                assertThat(base.getUserAppByNumber(1L, "catalog_verify").getId()).isEqualTo(id);
                var moved = ready.live().stream().map(item -> item == page ? new WorkspaceMenuForm(page.menu(), null, false) : item).toList();
                service.saveMenus(save(ready, moved));
                service.applyMenus(target(service.menus(APPLICATION)));
                var result = service.menus(APPLICATION);
                assertThat(result.live()).anySatisfy(item -> {
                    assertThat(item.menu().getId()).isEqualTo(page.menu().getId());
                    assertThat(item.menu().getNumber()).isEqualTo("help");
                    assertThat(item.enabled()).isFalse();
                    assertThat(item.parentNumber()).isNull();
                });
                base.disable(List.of(id));
                assertThatThrownBy(() -> base.getUserAppByNumber(1L, "catalog_verify")).isInstanceOf(BizException.class);
                assertThatThrownBy(() -> base.enable(List.of(id))).isInstanceOf(BizException.class).hasMessageContaining("启用至少一个页面");
                assertThatThrownBy(() -> base.deleteById(id)).isInstanceOf(BizException.class).hasMessageContaining("已投用");
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"help", "support"})
    void goingOnlineWaitsForThePageOrItsGroupToBeDisabled(String number) throws Exception {
        try (var permissions = mockStatic(StpUtil.class)) {
            var service = context.getBean(WorkspaceCatalogService.class);
            long id = database.transaction.execute(status -> {
                long appId = createApp(service);
                service.saveMenus(save(service.menus(APPLICATION), entries(appId)));
                service.applyMenus(target(service.menus(APPLICATION)));
                return appId;
            });
            try {
                var menu = service.menus(APPLICATION).live().stream().map(WorkspaceMenuForm::menu).filter(item -> number.equals(item.getNumber())).findFirst().orElseThrow();
                var management = context.getBean(MenuService.class);
                var development = context.getBean(AppDevelopmentService.class);
                database.verifyContention(
                        () -> management.disable(List.of(new MenuCommandForm(menu.getId(), menu.getVersion()))),
                        () -> assertThatThrownBy(() -> development.changeStatus(id, 0, true)).isInstanceOf(BizException.class).hasMessageContaining("启用至少一个页面"));
                assertThat(jdbc.queryForObject("SELECT enabled FROM t_sys_app WHERE id=?", Boolean.class, id)).isFalse();
                assertThat(jdbc.queryForObject("SELECT first_online_time IS NULL FROM t_sys_app_development WHERE app_id=?", Boolean.class, id)).isTrue();
            } finally {
                database.transaction.executeWithoutResult(status -> {
                    jdbc.update("DELETE FROM t_sys_menu WHERE app_id=?", id);
                    jdbc.update("DELETE FROM t_sys_permission WHERE app_id=? OR feature_id=-9700150", id);
                    jdbc.update("DELETE FROM t_sys_feature WHERE app_id=?", id);
                    jdbc.update("DELETE FROM t_sys_app WHERE id=?", id);
                });
            }
        }
    }

    @Test
    void draftRejectsUnsafeLinksBeforeTheyBecomeShared() {
        try (var permissions = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var service = context.getBean(WorkspaceCatalogService.class);
                long id = createApp(service);
                var entries = entries(id);
                var initial = service.menus(APPLICATION);
                for (String url : List.of("file:///help", "https://user@example.org/help", "https://user@示例.test/help")) {
                    entries.getFirst().menu().setExternalUrl(url);
                    assertThatThrownBy(() -> service.saveMenus(save(initial, entries))).isInstanceOf(BizException.class).hasMessageContaining("外部链接");
                }
                assertThat(service.menus(APPLICATION).id()).isNull();
            });
        }
    }

    @Test
    void aNewBillEntryCanReplaceTheLastOneInTheSameArrangementButCannotBeRemovedAlone() {
        try (var permissions = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var service = context.getBean(WorkspaceCatalogService.class);
                long id = createApp(service);
                jdbc.update("UPDATE t_sys_feature SET source='PLUGIN' WHERE id=-9700150");
                jdbc.update("""
                        INSERT INTO t_sys_bill_design(id,object_key,name,draft,published_version,feature_id,create_user,update_user)
                        VALUES(-9700153,'sys.catalog_verify.help','帮助','{}',1,-9700150,1,1)
                        """);
                jdbc.update("""
                        INSERT INTO t_sys_bill_release(id,design_id,published_version,name,definition,create_user)
                        VALUES(-9700154,-9700153,1,'帮助','{}',1)
                        """);
                var bill = entries(id).getFirst().menu();
                bill.setTargetType(MenuTargetTypeEnum.INTERNAL_PAGE);
                bill.setComponent("sys/catalog_verify/help");
                bill.setPath("/sys/catalog_verify/help");
                bill.setExternalUrl(null);
                bill.setExternalOpenMode(null);
                var management = context.getBean(MenuService.class);
                var originalId = management.save(bill);
                var current = service.menus(APPLICATION);
                var external = entries(id).getFirst().menu();
                external.setId(originalId);
                external.setVersion(current.live().getFirst().menu().getVersion());
                bill.setNumber("replacement");
                service.saveMenus(save(current, List.of(new WorkspaceMenuForm(external, null, true), new WorkspaceMenuForm(bill, null, false))));
                service.applyMenus(target(service.menus(APPLICATION)));
                var changed = service.menus(APPLICATION);
                assertThat(changed.live()).hasSize(2);
                var replacement = changed.live().stream().map(WorkspaceMenuForm::menu).filter(item -> "replacement".equals(item.getNumber())).findFirst().orElseThrow();
                replacement.setTargetType(MenuTargetTypeEnum.EXTERNAL_LINK);
                replacement.setExternalUrl(external.getExternalUrl());
                replacement.setExternalOpenMode(external.getExternalOpenMode());
                replacement.setComponent(null);
                replacement.setPath(null);
                service.saveMenus(save(changed, changed.live()));
                var pending = target(service.menus(APPLICATION));
                assertThatThrownBy(() -> service.applyMenus(pending)).isInstanceOf(BizException.class).hasMessageContaining("至少一个匹配入口");
                assertThat(service.menus(APPLICATION).id()).isEqualTo(pending.id());
            });
        }
    }

    @Test
    void concurrentBaseEditsInvalidateTheEntireDraftAndReplacementDraftHasItsOwnIdentity() {
        try (var permissions = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var service = context.getBean(WorkspaceCatalogService.class);
                long id = createApp(service);
                var empty = service.menus(APPLICATION);
                service.saveMenus(save(empty, entries(id)));
                var first = service.menus(APPLICATION);
                service.discardMenus(target(first));
                service.saveMenus(save(empty, entries(id)));
                var second = service.menus(APPLICATION);
                assertThat(first.id()).isNotEqualTo(second.id());
                assertThatThrownBy(() -> service.applyMenus(target(first))).isInstanceOf(BizException.class).hasMessageContaining("草稿已变化");
                service.applyMenus(target(second));
                var active = service.menus(APPLICATION);
                service.saveMenus(save(active, active.live()));
                var draft = service.menus(APPLICATION);
                jdbc.update("UPDATE t_sys_menu SET version=version+1,name='现场修改' WHERE app_id=? AND number='support'", id);
                assertThat(service.menus(APPLICATION).stale()).isTrue();
                assertThatThrownBy(() -> service.applyMenus(target(draft))).isInstanceOf(BizException.class).hasMessageContaining("运行菜单已变化");
                assertThat(jdbc.queryForObject("SELECT name FROM t_sys_menu WHERE app_id=? AND number='support'", String.class, id)).isEqualTo("现场修改");
            });
        }
    }

    @Test
    void catalogWritesAlwaysRequireTheOwningTransaction() {
        assertThatThrownBy(() -> context.getBean(AppDevelopmentService.class).activate(31)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> context.getBean(MenuArrangementService.class).snapshot(31, true)).isInstanceOf(IllegalStateException.class);
    }

    private long createApp(WorkspaceCatalogService service) {
        var form = new AppSaveForm();
        form.setDomainId(jdbc.queryForObject("SELECT id FROM t_sys_domain WHERE number='sys'", Long.class));
        form.setName("独立验证应用");
        form.setNumber("catalog_verify");
        var id = service.create(form);
        jdbc.update("INSERT INTO t_sys_feature(id,feature_key,app_id,default_name,source) VALUES (-9700150,'sys/catalog_verify/help',?,'帮助','EXTERNAL')", id);
        jdbc.update("INSERT INTO t_sys_permission(id,name,number,app_id) VALUES (-9700151,'帮助分组','sys:catalog_verify:support',?)", id);
        jdbc.update("INSERT INTO t_sys_permission(id,name,number,feature_id) VALUES (-9700152,'查看帮助','sys:catalog_verify:help:view',-9700150)");
        return id;
    }

    private static WorkspaceMenusCommandForm target(WorkspaceMenusVO menus) {
        return new WorkspaceMenusCommandForm(APPLICATION, menus.id(), menus.version());
    }

    private static WorkspaceMenusSaveForm save(WorkspaceMenusVO menus, List<WorkspaceMenuForm> entries) {
        return new WorkspaceMenusSaveForm(APPLICATION, menus.baseline(), menus.id(), menus.version(), entries);
    }

    private static List<WorkspaceMenuForm> entries(long id) {
        var group = new MenuSaveForm();
        group.setAppId(id);
        group.setNumber("support");
        group.setName("支持");
        group.setLevel(MenuLevelEnum.CATEGORY);
        group.setPermissionId(-9700151L);
        var page = new MenuSaveForm();
        page.setAppId(id);
        page.setNumber("help");
        page.setName("帮助");
        page.setLevel(MenuLevelEnum.PAGE);
        page.setFeatureId(-9700150L);
        page.setPermissionId(-9700152L);
        page.setTargetType(MenuTargetTypeEnum.EXTERNAL_LINK);
        page.setExternalOpenMode(ExternalOpenModeEnum.NEW_TAB);
        page.setExternalUrl("https://example.org/help");
        return List.of(new WorkspaceMenuForm(page, "support", true), new WorkspaceMenuForm(group, null, true));
    }
}
