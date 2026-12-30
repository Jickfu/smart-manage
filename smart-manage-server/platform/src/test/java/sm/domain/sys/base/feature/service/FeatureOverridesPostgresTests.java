package sm.domain.sys.base.feature.service;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.model.form.FeatureListForm;
import sm.domain.sys.base.feature.model.form.FeatureSaveForm;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class FeatureOverridesPostgresTests {
    @Test
    void catalogAndCombinedFiltersUseTheSameApplicationScope() throws Exception {
        var database = new PostgresWriteFixture(FeatureMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/feature/FeatureMapper.xml").getMapper(FeatureMapper.class);
        var service = new FeatureService(mapper, new FeatureTxService(mapper));
        var feature = service.detail(database.jdbc.queryForObject("SELECT id FROM t_sys_feature ORDER BY id LIMIT 1", Long.class));
        assertTrue(service.catalog().stream().anyMatch(row -> feature.getDomainId().equals(row.getDomainId())
                && feature.getAppId().equals(row.getAppId()) && feature.getAppName().equals(row.getAppName())));
        var form = new FeatureListForm();
        form.setAppId(feature.getAppId());
        form.setDomainId(feature.getDomainId());
        form.setKeyword(feature.getFeatureKey());
        assertTrue(service.listPage(form).getRecords().stream().anyMatch(row -> feature.getId().equals(row.getId())));
        form.setDomainId(-1L);
        assertTrue(service.listPage(form).getRecords().isEmpty());
    }

    @Test
    void featureDetailsUseOnlyTheCurrentPublishedPageTitle() throws Exception {
        var database = new PostgresWriteFixture(FeatureMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/feature/FeatureMapper.xml").getMapper(FeatureMapper.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("INSERT INTO t_sys_feature (id, feature_key, app_id, default_name, source) SELECT -981, 'sys/base/test_bill', id, '功能', 'PLUGIN' FROM t_sys_app WHERE number='base'");
            database.jdbc.update("INSERT INTO t_sys_bill_design (id, object_key, name, draft, published_version, feature_id, create_user, update_user) VALUES (-982, 'sys.base.test_bill', '草稿名称', '{}', 2, -981, 1, 1)");
            database.jdbc.update("INSERT INTO t_sys_bill_release (id, design_id, published_version, name, definition, create_user) VALUES (-983, -982, 1, '旧名称', '{}', 1), (-984, -982, 2, '已发布名称', '{}', 1)");
            var feature = mapper.selectDetailById(-981L);
            assertEquals("sys.base.test_bill", feature.getBillObjectKey());
            assertEquals("已发布名称", feature.getBillName());
        });
    }

    @Test
    void featurePathsRespectRegisteredKeysVisibilityAndOverrides() throws Exception {
        var database = new PostgresWriteFixture(FeatureMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/feature/FeatureMapper.xml").getMapper(FeatureMapper.class);
        var references = new FeatureReferenceService(mapper);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String key = database.jdbc.queryForObject("SELECT feature_key FROM t_sys_feature ORDER BY id LIMIT 1", String.class);
            database.jdbc.update("UPDATE t_sys_feature SET visible=true,custom_name='自定义', custom_seq=17 WHERE feature_key=?", key);
            var found = references.findVisiblePaths(Set.of(key, "not.registered"));
            assertEquals(1, found.size());
            var path = found.getFirst();
            assertEquals("自定义", path.featureName());
            assertEquals(17, path.featureSeq());
            assertEquals(key, path.featureKey());
            assertTrue(path.domainId() != null && path.appId() != null && path.featureId() != null);
            assertTrue(references.findVisiblePaths(Set.of()).isEmpty());
            assertTrue(references.lockVisibleFeature(key));
            database.jdbc.update("UPDATE t_sys_feature SET visible=false WHERE feature_key=?", key);
            assertTrue(references.findVisiblePaths(Set.of(key)).isEmpty());
            var bound = references.findBoundPath(key).orElseThrow();
            assertEquals(List.of(bound), references.findBoundPaths(Set.of(key, "not.registered")));
            assertTrue(references.findBoundPaths(Set.of()).isEmpty());
            assertEquals(false, bound.visible());
            assertEquals(false, references.lockVisibleFeature(key));
            assertEquals("自定义", bound.featureName());
            assertTrue(references.findBoundPath("not.registered").isEmpty());
        });
    }

    @Test
    void clearingOverridesRestoresDefaults() throws Exception {
        var database = new PostgresWriteFixture(FeatureMapper.class);
        var mapper = database.session().getMapper(FeatureMapper.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            Long id = database.jdbc.queryForObject("SELECT id FROM t_sys_feature ORDER BY id LIMIT 1", Long.class);
            database.jdbc.update("UPDATE t_sys_feature SET custom_name='旧名', custom_seq=15, description='旧描述' WHERE id=?", id);
            var feature = mapper.selectById(id);
            var form = new FeatureSaveForm();
            form.setId(id);
            form.setVersion(feature.getVersion());
            form.setVisible(feature.getVisible());
            form.setCustomName(" ");
            new FeatureTxService(mapper).save(form);
            var saved = mapper.selectById(id);
            assertNull(saved.getCustomName());
            assertNull(saved.getCustomSeq());
            assertNull(saved.getDescription());
        });
    }
}
