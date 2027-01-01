package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.base.menu.service.MenuArrangementService;
import sm.domain.sys.base.permission.service.PermissionRegistrationService;
import sm.domain.sys.development.appsolution.service.DirectoryCatalog.Binding;
import sm.domain.sys.development.appsolution.service.DirectoryCatalog.Local;
import sm.domain.sys.development.appsolution.service.DirectoryCatalog.Target;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Application;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Menu;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Member;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DirectoryInstallationTests {
    private static final String APP = "demo.office";
    private static final Application APPLICATION = new Application("office", "办公", "app", "#165dff", 1, null);
    private static final Menu GROUP = new Menu("trips", "差旅", null, null, "demo:office:trips", null, null, 1, false);
    private static final Menu PAGE = new Menu("travel", "申请", "trips", "demo.office.travel", "demo:office:travel:listPage", null, null, 1, true);
    private static final Menu EXTERNAL = new Menu("expense", "报销", null, "demo.office.expense", "demo:office:expense:listPage", null, null, 2, false);
    private final DirectoryCatalog catalog = mock(DirectoryCatalog.class);
    private final DirectoryLedger ledger = mock(DirectoryLedger.class);
    private final DirectoryInstallation installation = new DirectoryInstallation(catalog, ledger, JsonMapper.builder().build());
    private final String lineage = UUID.randomUUID().toString();

    private Manifest manifest(SolutionDirectory directory) {
        var bill = new Member("BILL", PAGE.objectKey(), PAGE.name(), 1, 2, "1".repeat(64), Map.of());
        var flow = new Member("FLOW", "travelReview", "申请审批", 1, 1, "2".repeat(64), Map.of());
        var manifest = new Manifest(directory == null ? 2 : 3, "travel", lineage, "差旅", APP, "1.0.0", "", List.of(bill, flow), directory, null);
        manifest.verify();
        return manifest;
    }

    @Test
    void firstApprovalNeedsAnAccessibleEntryAndAllExternalTargets() {
        when(catalog.target(APP, false)).thenReturn(new Target(1L, null, 0, false, null, null));
        var incoming = new SolutionDirectory(APPLICATION, List.of(PAGE, GROUP, EXTERNAL));
        var issues = new ArrayList<String>();
        var plan = installation.plan(manifest(incoming), false, issues);
        assertThat(plan.view().activate()).isTrue();
        assertThat(issues).anyMatch(issue -> issue.contains(EXTERNAL.objectKey()))
                .anyMatch(issue -> issue.contains("可见入口"));
        assertThrows(BizException.class, () -> installation.plan(manifest(null), false, issues));
    }

    @Test
    void deletedGroupPermissionMustStillBeCheckedByItsConfirmedId() {
        var original = new Menu(PAGE.number(), PAGE.name(), null, PAGE.objectKey(), PAGE.permission(), null, null, 1, true);
        var baseline = new SolutionDirectory(APPLICATION, List.of(original));
        var installed = new DirectoryLedger.Installed(baseline, 2L, Map.of(original.number(), 3L));
        var incoming = manifest(new SolutionDirectory(APPLICATION, List.of(original, GROUP)));
        var rows = Map.of(original.number(), new Local(3L, 1, original));
        when(ledger.owner(APP)).thenReturn(lineage);
        when(ledger.history(lineage)).thenReturn(new DirectoryLedger.History(baseline, installed));
        when(catalog.target(APP, false)).thenReturn(new Target(1L, 2L, 1, true, lineage, APPLICATION));
        when(catalog.menus(2L, false)).thenReturn(rows);
        when(catalog.menus(2L, true)).thenReturn(rows);
        when(catalog.groupPermissions(incoming.directory(), 2L)).thenReturn(Map.of(GROUP.permission(), 7L));
        var plan = installation.plan(incoming, false, new ArrayList<>());
        // 复算通过后，权限管理删除了尚未绑定的权限。模拟菜单写入器在持锁复核时拒绝该 ID。
        when(catalog.groupPermissions(incoming.directory(), 2L)).thenReturn(Map.of());
        var registration = mock(PermissionRegistrationService.class);
        var arrangement = mock(MenuArrangementService.class);
        var writer = new DirectoryWriter(catalog, ledger, mock(AppDevelopmentService.class), arrangement, registration);
        var failure = new BizException(ResultEnum.NOT_FOUND, "权限不存在");
        doThrow(failure).when(arrangement).upsert(anyList(), anyMap(), anyMap());
        assertThat(assertThrows(BizException.class, () -> writer.finish(incoming, plan, 2L))).isSameAs(failure);
        verify(arrangement).upsert(argThat(forms -> forms.size() == 1 && Long.valueOf(7L).equals(forms.getFirst().getPermissionId())), eq(Map.of()), eq(Map.of(GROUP.number(), GROUP.enabled())));
        verifyNoInteractions(registration);
    }

    @Test
    void externalObjectVersionIsPartOfApprovalAndHiddenFunctionsCannotGainEntries() {
        var baseline = new SolutionDirectory(APPLICATION, List.of(PAGE, GROUP));
        var installed = new DirectoryLedger.Installed(baseline, 2L, Map.of(PAGE.number(), 3L, GROUP.number(), 4L));
        when(ledger.owner(APP)).thenReturn(lineage);
        when(ledger.history(lineage)).thenReturn(new DirectoryLedger.History(baseline, installed));
        when(catalog.target(APP, false)).thenReturn(new Target(1L, 2L, 1, true, lineage, APPLICATION));
        when(catalog.menus(2L, false)).thenReturn(Map.of(PAGE.number(), new Local(3L, 1, PAGE), GROUP.number(), new Local(4L, 1, GROUP)));
        var incoming = manifest(new SolutionDirectory(APPLICATION, List.of(PAGE, GROUP, EXTERNAL)));
        var issues = new ArrayList<String>();
        when(catalog.bindings(2L)).thenReturn(Map.of(EXTERNAL.objectKey(), new Binding(5L, 6L, 1, true, "listPage")));
        var first = installation.plan(incoming, false, issues);
        when(catalog.bindings(2L)).thenReturn(Map.of(EXTERNAL.objectKey(), new Binding(5L, 6L, 2, true, "listPage")));
        var latest = installation.plan(incoming, false, issues);
        assertThat(latest.view().evidence()).isNotEqualTo(first.view().evidence());
        assertThat(issues).isEmpty();
        // 同一页面键在目标环境由报表占用时，不能把来源单据的列表入口改绑到查询权限。
        when(catalog.bindings(2L)).thenReturn(Map.of(EXTERNAL.objectKey(), new Binding(5L, 6L, 2, true, "query")));
        installation.plan(incoming, false, issues);
        assertThat(issues).singleElement().asString().contains("入口权限", EXTERNAL.objectKey());
        issues.clear();
        when(catalog.bindings(2L)).thenReturn(Map.of(EXTERNAL.objectKey(), new Binding(5L, 6L, 2, false, "listPage")));
        installation.plan(incoming, false, issues);
        assertThat(issues).singleElement().asString().contains("隐藏功能");
        assertThrows(BizException.class, () -> installation.plan(manifest(null), false, issues));
    }
}
