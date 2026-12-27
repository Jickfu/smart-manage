package sm.domain.sys.base.sysparam.service;

import java.util.List;
import java.util.Map;

import com.alicp.jetcache.Cache;
import com.alicp.jetcache.CacheResult;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.constant.BaseCacheName;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.sysparam.contract.SystemParameterReader;
import sm.domain.sys.base.sysparam.mapper.SysParamMapper;
import sm.domain.sys.base.sysparam.model.form.SysParamListForm;
import sm.domain.sys.base.sysparam.model.form.SysParamSaveForm;
import sm.system.helper.CacheHelper;
import sm.system.query.ListSqlQuery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SysParamPostgresTests {
    private final CacheHelper caches = mock(CacheHelper.class);
    private SysParamMapper mapper;
    private SysParamTxService service;
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;

    @BeforeEach
    void setUp() throws Exception {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(SysParamMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(config);
        factory.setDataSource(source);
        factory.setMapperLocations(new ClassPathResource("mapper/common/ListSqlQueryMapper.xml"),
                new ClassPathResource("mapper/sys/base/sysparam/SysParamMapper.xml"));
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        factory.setPlugins(interceptor);
        mapper = new SqlSessionTemplate(factory.getObject()).getMapper(SysParamMapper.class);
        service = new SysParamTxService(mapper, mock(FeatureReferenceService.class), mock(OrgReferenceReader.class), caches);
    }

    @Test
    void parameterDirectoryAndPagedCandidatesRespectScopeAndSearch() {
        var feature = mapper.selectDirectory().stream().filter(row -> "sys/base/param".equals(row.getFeatureKey())).findFirst().orElseThrow();
        var form = new SysParamListForm();
        form.setDomainId(feature.getDomainId());
        form.setAppId(feature.getAppId());
        form.setKeyword(feature.getFeatureKey());
        var result = mapper.selectFeaturePage(new Page<>(1, 1), form);
        assertEquals(1L, result.getTotal());
        assertEquals(feature.getId(), result.getRecords().getFirst().getId());
        form.setDomainId(-1L);
        assertEquals(0L, mapper.selectFeaturePage(new Page<>(1, 1), form).getTotal());
        // 功能归属与全局参数互斥，组合筛选应返回空集且保留所有范围条件。
        form.setDomainId(feature.getDomainId());
        form.setFeatureId(feature.getId());
        form.setGlobalOnly(true);
        form.setKeyword(null);
        assertEquals(0L, mapper.selectListPage(new Page<>(1, 1), form, ListSqlQuery.of(form, Map.of())).getTotal());
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidateOnlyCommittedChangesAndKeepTheCommittedResultOnCacheFailure() {
        Cache<Object, Object> cache = mock(Cache.class);
        var definition = BaseCacheCatalog.SYS_PARAM;
        when(caches.getCache(definition.name(), definition.cacheType(), definition.expireSeconds())).thenReturn(cache);
        when(cache.REMOVE(BaseCacheName.ALL_KEY)).thenThrow(new IllegalStateException("Redis unavailable"))
                .thenReturn(CacheResult.SUCCESS_WITHOUT_MSG);
        var form = new SysParamSaveForm();
        form.setNumber("VERIFY_INVALIDATION");
        form.setName("缓存失效验证");
        form.setValue("before");
        Long id = transaction.execute(status -> {
            Long saved = service.save(form);
            verifyNoInteractions(caches);
            return saved;
        });
        try {
            verify(cache).REMOVE(BaseCacheName.ALL_KEY);
            var existing = mapper.selectById(id);
            assertEquals("before", existing.getValue());
            form.setId(id);
            form.setVersion(existing.getVersion());
            form.setValue("rolled back");
            transaction.executeWithoutResult(status -> {
                service.save(form);
                status.setRollbackOnly();
            });
            assertEquals("before", mapper.selectById(id).getValue());
            verify(cache).REMOVE(BaseCacheName.ALL_KEY);
            transaction.executeWithoutResult(status -> service.deleteById(id));
            verify(cache, times(2)).REMOVE(BaseCacheName.ALL_KEY);
            assertNull(mapper.selectById(id));
        } finally {
            jdbc.update("DELETE FROM t_sys_param WHERE id = ? AND number = 'VERIFY_INVALIDATION'", id);
        }
    }

    @Test
    void impactOnlyCountsTheCurrentRegistrationTarget() {
        var reader = new SysParamService(mapper, service, mock(RegistrationPolicyAdminService.class),
                mock(SysParamCacheAccessor.class), mock(FeatureReferenceService.class));
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("UPDATE t_sys_param SET value = 'ORGANIZATION:42:职员' WHERE number = 'SELF_REGISTRATION_POLICY'");
            assertEquals(List.of(), reader.countReferences(List.of(41L)));
            assertEquals(1L, reader.countReferences(List.of(41L, 42L)).getFirst().count());
        });
    }

    @Test
    void currentValueBypassesSharedAndSessionCaches() {
        var cache = mock(SysParamCacheAccessor.class);
        when(cache.getAll()).thenReturn(Map.of("VERIFY_CURRENT", "cached"));
        SystemParameterReader reader = new SysParamService(mapper, service, mock(RegistrationPolicyAdminService.class),
                cache, mock(FeatureReferenceService.class));
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO t_sys_param(id, number, name, value) VALUES (-1, 'VERIFY_CURRENT', '开关', 'on')");
            assertEquals("cached", reader.getString("VERIFY_CURRENT"));
            assertEquals("on", reader.getCurrentValue("VERIFY_CURRENT"));
            // 同一事务内绕过 Mapper 更新，确认第二次读取不会复用第一次查询的结果。
            jdbc.update("UPDATE t_sys_param SET value = 'off' WHERE number = 'VERIFY_CURRENT'");
            assertEquals("off", reader.getCurrentValue("VERIFY_CURRENT"));
            assertNull(reader.getCurrentValue("VERIFY_MISSING"));
            status.setRollbackOnly();
        });
    }

    @Test
    void clearingFeatureMakesCustomParameterGlobal() {
        transaction.executeWithoutResult(status -> {
            Long featureId = jdbc.queryForObject("SELECT min(id) FROM t_sys_feature", Long.class);
            var form = new SysParamSaveForm();
            form.setNumber("VERIFY_SCOPE");
            form.setName("范围验证");
            form.setFeatureId(featureId);
            Long id = service.save(form);
            var saved = mapper.selectById(id);
            assertEquals(featureId, saved.getFeatureId());
            form.setId(id);
            form.setVersion(saved.getVersion());
            form.setFeatureId(null);
            service.save(form);
            assertNull(mapper.selectById(id).getFeatureId());
            status.setRollbackOnly();
        });
    }
}
