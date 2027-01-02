package sm.domain.sys.development.billdesign.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceNavigationMapper;
import sm.domain.sys.development.common.PublishedPages;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PublishedPagesPostgresTests {
    private static final String KEY = "sys.base.expense_summary";
    private static final long APP_ID = 31L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(FeatureMapper.class, MenuMapper.class, WorkspaceNavigationMapper.class);

    @Test
    void registersReportOnceAndUsesReleaseTitleAcrossCatalogsWithoutGrantingRoles() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/menu/MenuMapper.xml", "mapper/sys/base/feature/FeatureMapper.xml");
        var menu = session.getMapper(MenuMapper.class);
        var features = session.getMapper(FeatureMapper.class);
        var navigation = session.getMapper(WorkspaceNavigationMapper.class);
        var jdbc = database.jdbc;
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            PublishedPages.reserve(jdbc, KEY);
            jdbc.update("""
                    INSERT INTO t_sys_report(id,report_key,name,source_key,source_version,draft,version,create_user,update_user)
                    VALUES (-9461290,?,'统计草稿','sys.base.expense',1,'{}',1,1,1)
                    """, KEY);
            // 报表草稿未登记功能时，也不能被同编码的单据占用。
            assertThatThrownBy(() -> new BillCatalogWriter(jdbc).checkNew(KEY, APP_ID)).isInstanceOf(BizException.class).hasMessageContaining("报表占用");
            long featureId = PublishedPages.registerReport(jdbc, KEY, "费用统计", APP_ID, null, null, 1);
            jdbc.update("UPDATE t_sys_report SET feature_id=?,published_version=1 WHERE id=-9461290", featureId);
            jdbc.update("""
                    INSERT INTO t_sys_report_version(report_id,published_version,name,source_key,source_version,definition,create_user)
                    VALUES (-9461290,1,'费用统计','sys.base.expense',1,'{}',1)
                    """);
            PublishedPages.verifyReport(jdbc, KEY, APP_ID, featureId);
            assertThatThrownBy(() -> PublishedPages.checkNew(jdbc, KEY, APP_ID)).isInstanceOf(BizException.class);
            long entry = jdbc.queryForObject("SELECT id FROM t_sys_menu WHERE feature_id=? AND icon='BarChartOutlined' AND enabled", Long.class, featureId);
            assertThat(menu.publishedPages(APP_ID)).contains(new MenuMapper.PublishedPage(featureId, KEY, "费用统计", "REPORT"));
            assertThat(menu.lockPublishedFeature(featureId)).isEqualTo(featureId);
            assertThat(menu.lastPublishedEntry(entry)).isTrue();
            var detail = features.selectDetailById(featureId);
            assertThat(detail.getReportKey()).isEqualTo(KEY);
            assertThat(detail.getReportName()).isEqualTo("费用统计");
            assertThat(detail.getBillObjectKey()).isNull();
            assertThat(navigation.features(APP_ID)).filteredOn(item -> item.getId().equals(featureId)).singleElement().satisfies(item -> {
                assertThat(item.getReportKey()).isEqualTo(KEY);
                assertThat(item.getReportName()).isEqualTo("费用统计");
                assertThat(item.getBillName()).isNull();
            });
            assertThat(jdbc.queryForList("SELECT number FROM t_sys_permission WHERE feature_id=?", String.class, featureId))
                    .containsExactlyInAnyOrder("sys:base:expense_summary:query", "sys:base:expense_summary:print", "sys:base:expense_summary:export");
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_role_perms relation JOIN t_sys_permission permission ON permission.id=relation.permission_id
                    WHERE permission.feature_id=?
                    """, Integer.class, featureId)).isZero();
            jdbc.update("UPDATE t_sys_menu SET name='自定义入口' WHERE id=?", entry);
            assertThat(PublishedPages.registerReport(jdbc, KEY, "费用月报", APP_ID, featureId, "费用统计", 1)).isEqualTo(featureId);
            assertThat(jdbc.queryForObject("SELECT name FROM t_sys_menu WHERE feature_id=?", String.class, featureId)).isEqualTo("自定义入口");
            assertThat(jdbc.queryForObject("SELECT name FROM t_sys_permission WHERE feature_id=? AND number LIKE '%:query'", String.class, featureId)).isEqualTo("费用月报-查询");
        });
    }
}
