package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.billdesign.contract.BillStatistics.Filter;
import sm.domain.sys.development.billdesign.contract.BillStatistics.Group;
import sm.domain.sys.development.billdesign.contract.BillStatistics.Page;
import sm.domain.sys.development.billdesign.contract.BillStatistics.Row;
import sm.domain.sys.development.billdesign.contract.BillStatistics.Spec;
import sm.domain.sys.development.billdesign.contract.BillStatistics.Summary;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm.Grant;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillStatisticsPostgresTests extends BillConversionFixture {
    private static final String KEY = "sys.base.expense_stat";
    private static final LocalDate JANUARY = LocalDate.of(2030, 1, 31);
    private static final LocalDate FEBRUARY = JANUARY.plusDays(1);
    private static final Filter PERIOD = new Filter(JANUARY, FEBRUARY, null);
    private static final Spec AMOUNT = new Spec(KEY, 1, "actual", "DECIMAL", 2, "STATUS", List.of());
    private static final Spec COUNT = new Spec(KEY, 1, null, null, null, "MONTH", List.of());
    private static final String MODEL = """
            {"definition":{"objectKey":"sys.base.expense_stat","name":"费用单","operations":["save","submit"],"plugins":[],
             "dataPolicy":{"actions":["read"]},
             "entities":[{"id":"head","key":"head","name":"单头","tableName":"t_sys_expense_stat","fields":[
              {"id":"actual","key":"actual","name":"实际金额","type":"DECIMAL","column":"actual","rules":{"sumFieldId":"charge"}},
              {"id":"units","key":"units","name":"单位数","type":"INTEGER","column":"units"}]},
              {"id":"costs","key":"costs","name":"费用","tableName":"t_sys_expense_stat_cost","fields":[
              {"id":"charge","key":"charge","name":"费用金额","type":"DECIMAL","column":"charge"},
              {"id":"purpose","key":"purpose","name":"用途","type":"TEXT","column":"purpose"}]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
              {"id":"field1","type":"Field","fieldId":"actual"},{"id":"field2","type":"Field","fieldId":"units"}]},
              {"id":"grid","type":"EntryTable","entityId":"costs","children":[
              {"id":"field3","type":"Field","fieldId":"charge"},{"id":"field4","type":"Field","fieldId":"purpose"}]}]},
             "listFields":["actual"],"listView":{"detailId":"costs","columns":[{"id":"purposeCol","path":"purpose"},{"id":"amountCol","path":"actual"}],
              "quick":[],"common":[],"advanced":[],"defaultFilters":[],"fixedFilters":[{"path":"purpose","operator":"EQ","values":["报销"]}]}}}
            """;
    private DataScope scope = new DataScope(false, false, Set.of(1L), 1L);

    @Override
    protected void registerProviders() {
        // 仅装配平台单据。
    }

    @Override
    protected DataScope dataScope(long userId, long orgId, String resource, String action) {
        return userId == 1 ? scope : super.dataScope(userId, orgId, resource, action);
    }

    @Test
    void countsEachVisibleHeaderOnceAndRefreshesReadScopeOnEveryDrill() {
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            publishDesign(MODEL, false);
            long first = save(1, 1, JANUARY, false, "报销", "40.10", "59.90");
            long second = save(2, 1, JANUARY, false, "报销", "100");
            save(2, 1, JANUARY, false, "其他", "3000");
            save(2, 2, FEBRUARY, true, "报销", "0");
            var statistics = asListReader();
            assertThat(statistics.query(AMOUNT, PERIOD)).isEqualTo(new Summary(2, "200.00", List.of(new Group("A", 2, "200.00")), false));
            assertThat(statistics.details(AMOUNT, PERIOD, "A", 1, 1)).isEqualTo(new Page(2, List.of(new Row(second, Long.toString(second), JANUARY, "A", "100.00"))));
            assertThat(statistics.details(AMOUNT, PERIOD, "A", 2, 1).rows()).extracting(Row::id).containsExactly(first);
            assertThat(statistics.details(AMOUNT, PERIOD, "A", 3, 1)).isEqualTo(new Page(2, List.of()));

            scope = new DataScope(false, true, Set.of(), 1L);
            assertThat(statistics.query(AMOUNT, PERIOD).total()).isEqualTo("100.00");
            assertThat(statistics.details(AMOUNT, PERIOD, "A", 1, 10).rows()).extracting(Row::id).containsExactly(first);

            scope = new DataScope(false, false, Set.of(1L, 2L), 1L);
            var byMonth = new Spec(KEY, 1, "actual", "DECIMAL", 2, "MONTH", List.of());
            assertThat(statistics.query(byMonth, PERIOD)).isEqualTo(new Summary(3, "200.00",
                    List.of(new Group("2030-01", 2, "200.00"), new Group("2030-02", 1, "0.00")), false));
            assertThat(statistics.details(byMonth, PERIOD, "2030-02", 1, 10).rows()).extracting(Row::value).containsExactly("0.00");
            var drafts = new Spec(KEY, 1, "units", "INTEGER", 0, "STATUS", List.of("A"));
            assertThat(statistics.query(drafts, PERIOD).total()).isEqualTo("18014398509481986");
            assertThat(statistics.query(drafts, new Filter(JANUARY, FEBRUARY, "B"))).isEqualTo(new Summary(0, null, List.of(), false));
            assertThat(statistics.details(drafts, PERIOD, "B", 1, 10)).isEqualTo(new Page(0, List.of()));
            assertThat(statistics.query(AMOUNT, new Filter(FEBRUARY, FEBRUARY, "B"))).isEqualTo(new Summary(1, "0.00", List.of(new Group("B", 1, "0.00")), false));
            assertThat(statistics.details(byMonth, new Filter(FEBRUARY, FEBRUARY, null), "2030-01", 1, 10)).isEqualTo(new Page(0, List.of()));
        });
    }

    @Test
    void derivedAmountIsNotAvailableAfterFieldRevocationAndCountingStillRequiresListAccess() {
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            publishDesign(MODEL, false);
            save(1, 1, JANUARY, false, "报销", "12.34");
            var statistics = asListReader();
            statistics.authorize(AMOUNT);
            assertThat(statistics.query(AMOUNT, PERIOD).total()).isEqualTo("12.34");
            when(user.isAdministrator()).thenReturn(true);
            context.getBean(BillFieldAccessService.class).save(new BillFieldAccessForm(KEY, 1, 0,
                    List.of(new Grant("charge", List.of(), List.of()), new Grant("purpose", List.of(), List.of()))));
            when(user.isAdministrator()).thenReturn(false);
            assertThatThrownBy(() -> statistics.authorize(AMOUNT)).isInstanceOf(BizException.class).hasMessageContaining("读取权限");
            assertThatThrownBy(() -> statistics.query(AMOUNT, PERIOD)).isInstanceOf(BizException.class).hasMessageContaining("读取权限");
            assertThatThrownBy(() -> statistics.details(AMOUNT, PERIOD, "A", 1, 10)).isInstanceOf(BizException.class).hasMessageContaining("读取权限");
            assertThat(statistics.query(COUNT, PERIOD)).isEqualTo(new Summary(1, null, List.of(new Group("2030-01", 1, null)), false));
            assertThat(statistics.details(COUNT, PERIOD, "2030-01", 1, 10).rows().getFirst().value()).isNull();
            grant(List.of());
            assertThatThrownBy(() -> statistics.query(COUNT, PERIOD)).isInstanceOf(BizException.class).hasMessageContaining("无权执行");
            assertThatThrownBy(() -> statistics.details(COUNT, PERIOD, "2030-01", 1, 10)).isInstanceOf(BizException.class).hasMessageContaining("无权执行");
        });
    }

    @Test
    void refusesStaleDefinitionsInvalidFieldsAndUnboundedRequests() {
        var statistics = context.getBean(BillStatistics.class);
        assertThatThrownBy(() -> statistics.query(COUNT, PERIOD)).isInstanceOf(IllegalStateException.class);
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            publishDesign(MODEL, false);
            for (var invalid : List.of(
                    new Spec(KEY, 2, null, null, null, "STATUS", List.of()),
                    new Spec(KEY, 1, "charge", "DECIMAL", 2, "MONTH", List.of()),
                    new Spec(KEY, 1, "actual", "DECIMAL", 0, "MONTH", List.of()),
                    new Spec(KEY, 1, "actual", "INTEGER", 0, "STATUS", List.of()),
                    new Spec(KEY, 1, null, null, null, "STATUS", List.of("C")),
                    new Spec(KEY, 1, null, null, null, "YEAR", List.of()))) {
                assertThatThrownBy(() -> statistics.query(invalid, PERIOD)).isInstanceOf(BizException.class);
            }
            assertThatThrownBy(() -> statistics.query(COUNT, new Filter(FEBRUARY, JANUARY, null))).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> statistics.details(COUNT, PERIOD, "2030-13", 1, 10)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> statistics.details(COUNT, PERIOD, "2030-01", 1, 101)).isInstanceOf(BizException.class);
        });
    }

    private BillStatistics asListReader() {
        when(user.isAdministrator()).thenReturn(false);
        grant(List.of("sys:base:expense_stat:listPage"));
        return context.getBean(BillStatistics.class);
    }

    private long save(long userId, long orgId, LocalDate date, boolean submit, String purpose, String... amounts) {
        when(user.getUserId()).thenReturn(userId);
        when(user.getOrgId()).thenReturn(orgId);
        var lines = Arrays.stream(amounts).map(amount -> new BillSaveForm.Row(null, Map.of("charge", amount, "purpose", purpose))).toList();
        var form = new BillSaveForm(KEY, 1, orgId, null, null, date, Map.of("units", "9007199254740993"), Map.of("costs", lines), UUID.randomUUID());
        var service = context.getBean(BillRuntimeService.class);
        String id = submit ? service.submit(form) : service.save(form);
        when(user.getUserId()).thenReturn(1L);
        when(user.getOrgId()).thenReturn(1L);
        return Long.parseLong(id);
    }
}
