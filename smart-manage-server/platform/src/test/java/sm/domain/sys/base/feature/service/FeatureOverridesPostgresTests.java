package sm.domain.sys.base.feature.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.model.form.FeatureSaveForm;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertNull;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class FeatureOverridesPostgresTests {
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
