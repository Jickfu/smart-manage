package sm.domain.sys.base.menu.mapper;

import java.util.Map;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import org.apache.ibatis.mapping.BoundSql;
import org.junit.jupiter.api.Test;

import sm.test.MapperXmlTestSupport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MenuMapperXmlTests {
    private static final String MAPPER_RESOURCE = "mapper/sys/base/menu/MenuMapper.xml";

    @Test
    void userMenuQueryUsesCurrentMenuLevelCodes() {
        MybatisConfiguration configuration = MapperXmlTestSupport.load("mapper/common/ListSqlQueryMapper.xml", MAPPER_RESOURCE);

        BoundSql boundSql = configuration
                .getMappedStatement(MenuMapper.class.getName() + ".selectUserMenus")
                .getBoundSql(Map.of("userId", 1L, "orgId", 1L, "appId", 31L, "admin", true));
        String normalizedSql = boundSql.getSql().replaceAll("\\s+", " ");

        assertTrue(normalizedSql.contains("a.level IN (0, 1)"));
        assertTrue(normalizedSql.contains("b.id = a.app_id AND b.enabled"));
        assertTrue(normalizedSql.contains("c.id = b.domain_id AND c.enabled"));
        assertFalse(normalizedSql.contains("a.level IN (2, 3)"));
    }

    @Test
    void fullColumnUpdateIncludesFeatureAndExternalNavigationFields() {
        MybatisConfiguration configuration = MapperXmlTestSupport.load("mapper/common/ListSqlQueryMapper.xml", MAPPER_RESOURCE);

        BoundSql boundSql = configuration
                .getMappedStatement(MenuMapper.class.getName() + ".updateAllColumns")
                .getBoundSql(new sm.domain.sys.base.menu.model.entity.MenuEntity());
        String normalizedSql = boundSql.getSql().replaceAll("\\s+", " ");

        assertTrue(normalizedSql.contains("feature_id = ?"));
        assertTrue(normalizedSql.contains("target_type = ?"));
        assertTrue(normalizedSql.contains("external_url = ?"));
        assertTrue(normalizedSql.contains("external_open_mode = ?"));
    }
}
