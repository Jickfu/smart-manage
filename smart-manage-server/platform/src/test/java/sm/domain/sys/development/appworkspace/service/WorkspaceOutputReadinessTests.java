package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billprint.service.PrintReadinessService;
import sm.domain.sys.development.billprint.service.PrintReadinessService.Column;
import sm.domain.sys.development.billprint.service.PrintReadinessService.Template;
import sm.domain.sys.development.billprint.service.PrintReadinessService.Validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkspaceOutputReadinessTests {
    private static final String APP = "test.office";
    private static final String KEY = APP + ".travel";
    private static final Template TEMPLATE = new Template(APP + ".trip", "出差单", 3, KEY, false, true, 2);
    private final WorkspaceAccess access = mock(WorkspaceAccess.class);
    private final PrintReadinessService prints = mock(PrintReadinessService.class);
    private final BillReadinessService bills = mock(BillReadinessService.class);
    private final WorkspaceOutputReadiness output = new WorkspaceOutputReadiness(access, prints, bills);
    private final ReadinessSubject subject = new ReadinessSubject(4, 5, "申请人", true, false, Map.of(), Set.of());

    private List<Item> check(Scenario scenario) {
        var items = new ArrayList<Item>();
        output.inspect(new WorkspaceReadinessForm(APP, KEY, scenario, 4L, 5L), List.of(TEMPLATE), subject, items);
        return items;
    }

    @Test
    void checkingRolesCannotSeeUnrelatedTemplateOrStorageMetadata() {
        assertThat(output.templates(APP)).isEmpty();
        assertThat(check(Scenario.BILL_PRINT)).singleElement().satisfies(item -> {
            assertThat(item.location()).isEqualTo("NONE");
            assertThat(item.status()).isEqualTo("REVIEW");
            assertThat(item.code()).isEqualTo(KEY);
        });
        assertThat(check(Scenario.EDIT)).isEmpty();
        verifyNoInteractions(prints, bills);
    }

    @Test
    void exportChecksStorageButNeverRequiresFontOrPrintTemplate() {
        when(access.allowed("STORAGE", true)).thenReturn(true);
        assertThat(check(Scenario.REPORT_EXPORT)).anyMatch(item -> "文件中心".equals(item.check()) && "BLOCK".equals(item.status()));
        verify(prints, never()).fontAvailable();
        verify(prints, never()).verify(org.mockito.ArgumentMatchers.anyList());
        verifyNoInteractions(bills);
    }

    @Test
    void templatesFromOneSourceShareThePermissionCheckAndKeepTheirOwnFailures() {
        var other = new Template(APP + ".another", "其他", 1, KEY, false, true, 1);
        var selected = List.of(TEMPLATE, other);
        when(access.allowed("PRINT", true)).thenReturn(true);
        when(prints.verify(selected)).thenReturn(List.of(new Validation(TEMPLATE, List.of(), null), new Validation(other, List.of(), "来源已换版")));
        when(bills.fields(KEY, 5L, 4L)).thenReturn(BillFieldAccess.UNRESTRICTED);
        var items = new ArrayList<Item>();
        output.inspect(new WorkspaceReadinessForm(APP, KEY, Scenario.BILL_PRINT, 4L, 5L), selected, subject, items);
        assertThat(items).anyMatch(item -> TEMPLATE.key().equals(item.code()) && "PASS".equals(item.status()))
                .anyMatch(item -> other.key().equals(item.code()) && "来源已换版".equals(item.reason()) && "BLOCK".equals(item.status()));
        verify(prints).verify(selected);
        verify(bills).fields(KEY, 5L, 4L);
    }

    @Test
    void outputExplainsChildAndSymbolFieldsWithoutDisclosingValues() {
        when(access.allowed("PRINT", true)).thenReturn(true);
        var columns = List.of(new Column("条码", "$number"), new Column("二维码", "supplier"), new Column("子分录 / trips", "cost"));
        when(prints.verify(List.of(TEMPLATE))).thenReturn(List.of(new Validation(TEMPLATE, columns, null)));
        when(bills.fields(KEY, 5L, 4L)).thenReturn(new BillFieldAccess(Set.of("supplier", "cost"), Set.of()));
        var result = check(Scenario.BILL_PRINT);
        assertThat(result).filteredOn(item -> "打印字段".equals(item.check())).extracting(Item::path).containsExactly("二维码 / supplier", "子分录 / trips / cost");
        assertThat(result).anyMatch(item -> "BLOCK".equals(item.status()) && "当前实例字体".equals(item.check()));
        verify(prints, never()).storageConfigured();
    }
}
