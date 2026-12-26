package sm.domain.sys.base.user.quicklaunch.mapper;

import java.util.HashMap;
import java.util.Map;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import org.apache.ibatis.mapping.BoundSql;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.user.quicklaunch.model.enums.HomeScopeEnum;
import sm.test.MapperXmlTestSupport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserHomeQuickLaunchMapperXmlTests {
    private static final String MAPPER_RESOURCE = "mapper/sys/base/user/UserHomeQuickLaunchMapper.xml";

    @Test
    void ordinaryUserItemsAreFilteredByCurrentOrganizationPermission() {
        BoundSql boundSql = mappedStatement("selectCurrentUserItems", parameters(false, 20L));
        String normalizedSql = boundSql.getSql().replaceAll("\\s+", " ");

        assertTrue(normalizedSql.contains("b.user_id = ?"));
        assertTrue(normalizedSql.contains("b.org_id = ?"));
        assertTrue(normalizedSql.contains("b.permission_id IN (SELECT permission_id FROM effective_permission)"));
        assertTrue(normalizedSql.contains("b.parent_id = 0 OR d.permission_id IN (SELECT permission_id FROM effective_permission)"));
        assertTrue(normalizedSql.contains("a.app_id = ?"));
        assertTrue(normalizedSql.contains("b.app_id = ?"));
    }

    @Test
    void administratorSystemItemsUseNullApplicationScopeWithoutRoleJoin() {
        BoundSql boundSql = mappedStatement("selectCurrentUserItems", parameters(true, null));
        String normalizedSql = boundSql.getSql().replaceAll("\\s+", " ");

        assertTrue(normalizedSql.contains("a.app_id IS NULL"));
        assertTrue(normalizedSql.contains("b.level = 1"));
        assertTrue(normalizedSql.contains("d.level = 0 AND d.enabled"));
        assertFalse(normalizedSql.contains("v_sys_user_effective_role"));
    }

    @Test
    void optionsUseTheSameMenuVisibilityWithoutRequiringSavedPreferences() {
        String sql = mappedStatement("selectAccessibleOptions", parameters(false, null)).getSql().replaceAll("\\s+", " ");

        assertTrue(sql.contains("b.user_id = ?"));
        assertTrue(sql.contains("b.org_id = ?"));
        assertTrue(sql.contains("a.enabled AND b.enabled AND c.enabled"));
        assertTrue(sql.contains("b.permission_id IN (SELECT permission_id FROM effective_permission)"));
        assertTrue(sql.contains("b.parent_id = 0 OR d.permission_id IN (SELECT permission_id FROM effective_permission)"));
        assertFalse(sql.contains("t_sys_user_home_quick_launch"));
        assertFalse(sql.contains("b.app_id = ?"));

        String admin = mappedStatement("selectAccessibleOptions", parameters(true, 20L)).getSql();
        assertTrue(admin.contains("b.app_id = ?"));
        assertFalse(admin.contains("v_sys_user_effective_role"));
    }

    private BoundSql mappedStatement(String statement, Map<String, Object> parameters) {
        MybatisConfiguration configuration = MapperXmlTestSupport.load(MAPPER_RESOURCE);
        return configuration
                .getMappedStatement(UserHomeQuickLaunchMapper.class.getName() + "." + statement)
                .getBoundSql(parameters);
    }

    private Map<String, Object> parameters(boolean administrator, Long appId) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("userId", 10L);
        parameters.put("orgId", 30L);
        parameters.put("administrator", administrator);
        parameters.put("scope", appId == null ? HomeScopeEnum.SYSTEM : HomeScopeEnum.APPLICATION);
        parameters.put("appId", appId);
        return parameters;
    }
}
