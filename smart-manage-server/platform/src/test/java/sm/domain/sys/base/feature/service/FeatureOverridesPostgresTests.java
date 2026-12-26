package sm.domain.sys.base.feature.service;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.model.form.FeatureSaveForm;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class FeatureOverridesPostgresTests {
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
            database.jdbc.update("UPDATE t_sys_feature SET visible=false WHERE feature_key=?", key);
            assertTrue(references.findVisiblePaths(Set.of(key)).isEmpty());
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
