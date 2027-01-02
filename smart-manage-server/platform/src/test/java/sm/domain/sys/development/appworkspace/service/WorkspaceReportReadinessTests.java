package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.report.service.ReportReadinessService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkspaceReportReadinessTests {
    private static final String APP = "demo.office";
    private final WorkspaceAccess access = mock(WorkspaceAccess.class);
    private final ReportReadinessService reports = mock(ReportReadinessService.class);
    private final BillReadinessService bills = mock(BillReadinessService.class);
    private final WorkspaceConversionReadiness conversions = mock(WorkspaceConversionReadiness.class);
    private final WorkspaceReportReadiness readiness = new WorkspaceReportReadiness(access, reports, bills, mock(UserDataScopeReader.class), conversions);

    private List<Item> inspect(String key) {
        var items = new ArrayList<Item>();
        readiness.inspect(new WorkspaceReadinessForm(APP, key, Scenario.CONFIG, null, null), 1L, null, items, check -> {
            throw new AssertionError("核对发布配置不检查人员报表菜单");
        });
        return items;
    }

    @Test
    void skippedChecksAreVisibleWithoutDisclosingWhetherReportsOrCardsExist() {
        assertThat(inspect(null)).singleElement().satisfies(item -> {
            assertThat(item.status()).isEqualTo("REVIEW");
            assertThat(item.check()).isEqualTo("报表与首页");
            assertThat(item.code()).isEqualTo(APP);
        });
        assertThat(inspect(APP + ".travel")).isEmpty();
        verifyNoInteractions(reports);

        when(access.allowed("REPORT", true)).thenReturn(true);
        assertThat(inspect(null)).singleElement().satisfies(item -> {
            assertThat(item.status()).isEqualTo("REVIEW");
            assertThat(item.check()).isEqualTo("首页编排");
        });
        verify(reports).reports(APP);
        verify(reports, never()).home(APP);
    }
}
