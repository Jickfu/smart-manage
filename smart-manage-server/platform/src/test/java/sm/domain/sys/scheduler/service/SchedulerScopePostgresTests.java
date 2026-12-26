package sm.domain.sys.scheduler.service;

import java.util.List;

import com.alibaba.druid.sql.visitor.ParameterizedOutputVisitorUtils;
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
import org.mapstruct.factory.Mappers;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.scheduler.contract.SchedulerJobDefinition;
import sm.domain.sys.scheduler.converter.JobLogConverter;
import sm.domain.sys.scheduler.job.ArchiveSystemLogJob;
import sm.domain.sys.scheduler.job.PurgeSystemLogHistoryJob;
import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.form.JobListForm;
import sm.domain.sys.scheduler.model.form.JobLogListForm;
import sm.domain.sys.scheduler.model.form.JobSaveForm;
import sm.domain.sys.scheduler.model.vo.SchedulerCatalogNodeVO;
import sm.system.exception.BizException;
import sm.system.query.ListSqlQuery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实迁移和 Mapper 验证业务归属筛选、目录快照及历史分区兼容性。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SchedulerScopePostgresTests {
    private final MybatisConfiguration configuration = new MybatisConfiguration();
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private JobMapper jobMapper;
    private JobLogMapper logMapper;
    private JobLogService logService;
    private JobExecutionTxService executions;

    @BeforeEach
    void setUp() throws Exception {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        configuration.setMapUnderscoreToCamelCase(true);
        // JDBC 夹具直接改表，避免同一事务内 MyBatis 一级缓存遮蔽真实数据库变化。
        configuration.setLocalCacheScope(org.apache.ibatis.session.LocalCacheScope.STATEMENT);
        configuration.addMapper(JobMapper.class);
        configuration.addMapper(JobLogMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(configuration);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        factory.setPlugins(interceptor);
        factory.setMapperLocations(new ClassPathResource("mapper/sys/scheduler/JobMapper.xml"),
                new ClassPathResource("mapper/sys/scheduler/JobLogMapper.xml"),
                new ClassPathResource("mapper/common/ListSqlQueryMapper.xml"));
        var session = new SqlSessionTemplate(factory.getObject());
        jobMapper = session.getMapper(JobMapper.class);
        logMapper = session.getMapper(JobLogMapper.class);
        logService = new JobLogService(logMapper, Mappers.getMapper(JobLogConverter.class));
        var proxy = new ProxyFactory(new JobExecutionTxService(logMapper, jobMapper));
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(transaction.getTransactionManager(), new AnnotationTransactionAttributeSource(false)));
        executions = (JobExecutionTxService) proxy.getProxy();
    }

    @Test
    void taskScopeUsesCurrentAppWhileLogsKeepExecutionScopeAfterMoveAndDeletion() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            var catalogService = new SchedulerCatalogService(jobMapper, logMapper);
            // 没有执行记录也展示业务目录，包括尚无应用的领域。
            assertTrue(catalogService.executions().stream().anyMatch(node -> node.key().equals("domain:9400000011") && node.children().isEmpty()));
            assertTrue(logMapper.selectCatalog().stream().anyMatch(row -> Long.valueOf(9400000020L).equals(row.getAppId())));
            var form = new JobListForm();
            form.setDomainId(9400000010L);
            form.setAppId(9400000020L);
            form.setPageSize(1);
            var page = jobMapper.selectListPage(new Page<>(1, 1), form, new ListSqlQuery(List.of(), null, null));
            assertEquals(2, page.getTotal());
            assertEquals(1, page.getRecords().size());
            assertEquals("原应用", page.getRecords().getFirst().getAppName());
            assertEquals(9400000010L, jobMapper.selectExecutionSnapshot(9400000030L).getDomainId());
            insertExecution(9400000040L, 9400000010L, "原领域", "原应用");

            jdbc.update("UPDATE t_sys_app SET domain_id=9400000011,name='新应用' WHERE id=9400000020");
            assertEquals(0, jobMapper.selectListPage(new Page<>(1, 1), form,
                    new ListSqlQuery(List.of(), null, null)).getTotal());
            assertEquals(9400000011L, jobMapper.selectExecutionSnapshot(9400000030L).getDomainId());
            insertExecution(9400000041L, 9400000011L, "新领域", "新应用");
            var catalog = catalogService.executions();
            var currentDomain = catalog.stream().filter(node -> node.key().equals("domain:9400000011")).findFirst().orElseThrow();
            assertEquals("app:9400000011:9400000020", currentDomain.children().getFirst().key());
            assertEquals("新应用", currentDomain.children().getFirst().title());
            var logForm = new JobLogListForm();
            logForm.setDomainId(9400000010L);
            assertEquals(0, logService.listPage(logForm).getTotal());
            logForm.setDomainId(9400000011L);
            assertEquals(2, logService.listPage(logForm).getTotal());
            // 应用节点按日志保存的应用 ID 过滤，不能再叠加执行时领域快照。
            logForm.setAppId(9400000020L);
            logForm.setDomainId(9400000010L);
            assertEquals(2, logService.listPage(logForm).getTotal());

            jdbc.update("DELETE FROM t_sys_job WHERE id IN (9400000030,9400000031)");
            jdbc.update("DELETE FROM t_sys_app WHERE id=9400000020");
            jdbc.update("DELETE FROM t_sys_domain WHERE id IN (9400000010,9400000011)");
            logForm.setDomainId(null);
            logForm.setAppId(null);
            var logs = logService.listPage(logForm);
            assertEquals(2, logs.getTotal());
            var startSecond = logs.getRecords().stream().filter(row -> row.getId() == 9400000040L)
                    .findFirst().orElseThrow().getStartTime().withNano(0);
            var detail = logService.detail(9400000040L, startSecond);
            assertThrows(BizException.class, () -> logService.detail(9400000040L, startSecond.plusSeconds(1)));
            assertThrows(BizException.class, () -> logService.detail(9400000040L, null));
            assertEquals("原应用", detail.getAppName());
            assertEquals("原领域", detail.getDomainName());
            assertEquals("scheduler-node", detail.getInstanceId());
            assertEquals("fire-9400000040", detail.getFireInstanceId());
            assertTrue(logMapper.selectCatalog().stream().noneMatch(row -> Long.valueOf(9400000020L).equals(row.getAppId())));
            assertNull(jobMapper.selectExecutionSnapshot(9400000030L));

            // 转储依靠同构父表；变更后的快照列必须能随整月分区一同转入历史。
            jdbc.execute("CREATE TABLE scheduler_scope_archive_probe PARTITION OF t_sys_job_log FOR VALUES FROM ('1900-01-01') TO ('1900-02-01')");
            jdbc.update("INSERT INTO t_sys_job_log (id,job_id,job_name,start_time,status,domain_id,domain_name,app_id,app_name) VALUES (9400000042,9400000030,'历史任务','1900-01-02','SUCCESS',9400000010,'原领域',9400000020,'原应用')");
            jdbc.execute("ALTER TABLE t_sys_job_log DETACH PARTITION scheduler_scope_archive_probe");
            jdbc.execute("ALTER TABLE t_sys_job_log_history ATTACH PARTITION scheduler_scope_archive_probe FOR VALUES FROM ('1900-01-01') TO ('1900-02-01')");
            assertEquals("原应用", jdbc.queryForObject("SELECT app_name FROM t_sys_job_log_history WHERE id=9400000042", String.class));
        });
    }

    @Test
    void executionCatalogUsesCurrentJobsWhileExactFilterKeepsEarlierSnapshots() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            jdbc.update("INSERT INTO t_sys_app(id,name,number,icon,domain_id) VALUES (9400000021,'新应用','verify-scheduler-new-app','ClockCircleOutlined',9400000011)");
            var catalog = new SchedulerCatalogService(jobMapper, logMapper);
            var emptyApp = new SchedulerCatalogNodeVO("app:9400000011:9400000021", "新应用", List.of());
            // 任务列表仍止于应用，执行目录按当前定义展开，未执行的同名任务也可以区分。
            assertEquals(List.of(new SchedulerCatalogNodeVO("app:9400000010:9400000020", "原应用", List.of())),
                    domainApps(catalog.jobs(), "domain:9400000010"));
            var before = catalog.executions();
            assertEquals(List.of(emptyApp), domainApps(before, "domain:9400000011"));
            assertEquals(List.of(new SchedulerCatalogNodeVO("app:9400000010:9400000020", "原应用", List.of(
                    new SchedulerCatalogNodeVO("job:9400000030", "同名任务（verify-scheduler-one）", List.of()),
                    new SchedulerCatalogNodeVO("job:9400000031", "同名任务（verify-scheduler-two）", List.of())))),
                    domainApps(before, "domain:9400000010"));

            jdbc.update("""
                    INSERT INTO t_sys_job_log(id,job_id,job_name,start_time,status,domain_id,domain_name,app_id,app_name)
                    VALUES (9400000040,9400000030,'同名任务',now(),'SUCCESS',9400000010,'原领域',9400000020,'原应用'),
                           (9400000041,9400000031,'同名任务',now(),'SUCCESS',9400000010,'原领域',9400000020,'原应用')
                    """);
            jdbc.update("UPDATE t_sys_job SET app_id=9400000021,job_name='改名任务' WHERE id=9400000030");
            jdbc.update("""
                    INSERT INTO t_sys_job_log(id,job_id,job_name,start_time,status,domain_id,domain_name,app_id,app_name)
                    VALUES (9400000042,9400000030,'改名任务',now(),'SUCCESS',9400000011,'新领域',9400000021,'新应用')
                    """);
            var after = catalog.executions();
            assertEquals(List.of(new SchedulerCatalogNodeVO("job:9400000031", "同名任务", List.of())),
                    domainApps(after, "domain:9400000010").getFirst().children());
            assertEquals(List.of(new SchedulerCatalogNodeVO("job:9400000030", "改名任务", List.of())),
                    domainApps(after, "domain:9400000011").getFirst().children());

            // 仅按任务 ID 检索，覆盖两次归属，排除同名任务。删除定义只移除叶子。
            var logForm = new JobLogListForm();
            logForm.setJobId(9400000030L);
            var records = logService.listPage(logForm).getRecords();
            assertEquals(List.of(9400000042L, 9400000040L), records.stream().map(row -> row.getId()).toList());
            jdbc.update("DELETE FROM t_sys_job WHERE id=9400000030");
            assertEquals(List.of(emptyApp), domainApps(catalog.executions(), "domain:9400000011"));
            assertEquals(records, logService.listPage(logForm).getRecords());
        });
    }

    private List<SchedulerCatalogNodeVO> domainApps(List<SchedulerCatalogNodeVO> catalog, String domainKey) {
        return catalog.stream().filter(node -> domainKey.equals(node.key())).findFirst().orElseThrow().children();
    }

    @Test
    void executionSnapshotIsCompatibleWithSlowSqlStatistics() {
        // PostgreSQL 支持的锁语法也必须能通过 Druid 合并解析，否则每次调度都会输出错误日志。
        var statement = configuration.getMappedStatement(JobMapper.class.getName() + ".selectExecutionSnapshot");
        var sql = statement.getBoundSql(java.util.Map.of("id", 9400000030L)).getSql();
        ParameterizedOutputVisitorUtils.parameterize(sql, com.alibaba.druid.DbType.postgresql);
    }

    @Test
    void runtimeKeepsNewestStartDespiteLateCompletionAndLogRemoval() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            Long jobId = 9400000030L;
            assertNull(jobMapper.selectRuntime(jobId));
            var first = executions.start(jobId, false, "scheduler-node", "first");
            var latest = executions.start(jobId, false, "scheduler-node", "latest");
            var result = new JobLogEntity();
            result.setStatus("FAILED");
            assertEquals(1, executions.finish(jobId, first.getId(), first.getStartTime(), result));
            assertEquals("RUNNING", jobMapper.selectRuntime(jobId).status());
            result.setStatus("SUCCESS");
            result.setEndTime(latest.getStartTime().plusSeconds(1));
            result.setDurationMs(1000L);
            assertEquals(1, executions.finish(jobId, latest.getId(), latest.getStartTime(), result));
            result.setStatus("UNKNOWN");
            assertEquals(0, executions.finish(jobId, latest.getId(), latest.getStartTime(), result));
            assertEquals(1000L, jdbc.queryForObject("SELECT duration_ms FROM t_sys_job_runtime WHERE job_id=?", Long.class, jobId));

            // 明细已不可查时，列表和详情仍只依赖摘要；同名但从未执行的任务必须保留。
            assertEquals(2, jdbc.update("DELETE FROM t_sys_job_log WHERE job_id=?", jobId));
            assertEquals("SUCCESS", jobMapper.selectRuntime(jobId).status());
            var form = new JobListForm();
            form.setAppId(9400000020L);
            var page = jobMapper.selectListPage(new Page<>(1, 10), form, new ListSqlQuery(List.of(), null, null));
            assertEquals(2, page.getTotal());
            var row = page.getRecords().stream().filter(item -> item.getId().equals(jobId)).findFirst().orElseThrow();
            assertEquals("SUCCESS", row.getLastExecuteStatus());
            assertEquals(latest.getStartTime(), row.getLastExecuteTime());
            assertTrue(page.getRecords().stream().anyMatch(item -> item.getId() == 9400000031L && item.getLastExecuteTime() == null));

            // 相同开始时间按执行 ID 比较。晚到的旧记录不能把完成状态改回 RUNNING。
            assertEquals(0, jobMapper.startRuntime(latest));
            latest.setId(latest.getId() + 1);
            assertEquals(1, jobMapper.startRuntime(latest));
            assertEquals("RUNNING", jobMapper.selectRuntime(jobId).status());
            first.setId(latest.getId() + 1);
            first.setStartTime(latest.getStartTime().minusNanos(1000));
            assertEquals(0, jobMapper.startRuntime(first));
        });
    }

    @Test
    void deletionRemovesOnlyRuntimeAndLateResultCannotRestoreIt() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            Long jobId = 9400000030L;
            executions.start(jobId, true, "scheduler-node", "cron");
            assertEquals("SKIPPED", jobMapper.selectRuntime(jobId).status());
            var manual = executions.start(jobId, false, "scheduler-node", "manual");
            assertEquals("RUNNING", jobMapper.selectRuntime(jobId).status());
            new JobTxService(jobMapper, null, null).deleteById(jobId, 0);
            var result = new JobLogEntity();
            result.setStatus("SUCCESS");
            assertEquals(1, executions.finish(jobId, manual.getId(), manual.getStartTime(), result));
            assertNull(jobMapper.selectRuntime(jobId));
            assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM t_sys_job_log WHERE job_id=?", Integer.class, jobId));
        });
    }

    @Test
    void failedRuntimeUpdateRollsBackLogAndAllowsUnknownRetry() {
        transaction.executeWithoutResult(status -> seed());
        Long jobId = 9400000030L;
        try {
            var execution = executions.start(jobId, false, "scheduler-node", "retry");
            var result = new JobLogEntity();
            // 摘要的状态约束拒绝写入，前一条日志更新也必须回滚。
            result.setStatus("INVALID");
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> executions.finish(jobId, execution.getId(), execution.getStartTime(), result));
            assertEquals("RUNNING", jdbc.queryForObject("SELECT status FROM t_sys_job_log WHERE job_id=?", String.class, jobId));
            result.setStatus("UNKNOWN");
            assertEquals(1, executions.finish(jobId, execution.getId(), execution.getStartTime(), result));
            assertEquals("UNKNOWN", jobMapper.selectRuntime(jobId).status());
        } finally {
            transaction.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM t_sys_job_runtime WHERE job_id=?", jobId);
                jdbc.update("DELETE FROM t_sys_job_log WHERE job_id=?", jobId);
                jdbc.update("DELETE FROM t_sys_job WHERE id IN (9400000030,9400000031)");
                jdbc.update("DELETE FROM t_sys_app WHERE id=9400000020");
                jdbc.update("DELETE FROM t_sys_domain WHERE id IN (9400000010,9400000011)");
            });
        }
    }

    @Test
    void logJobTemplatesMatchDatabaseDefaults() {
        var json = JsonMapper.builder().build();
        for (var job : List.of(ArchiveSystemLogJob.class, PurgeSystemLogHistoryJob.class)) {
            String defaults = jdbc.queryForObject(
                    "SELECT job_data FROM t_sys_job WHERE job_class_name=? AND is_system", String.class, job.getName());
            assertEquals(json.readTree(defaults),
                    json.readTree(job.getAnnotation(SchedulerJobDefinition.class).parameterTemplate()));
        }
    }

    @Test
    void blankMutexKeyActuallyRemovesResourceExclusion() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            jdbc.update("UPDATE t_sys_job SET mutex_key='old',job_data='null',description='old' WHERE id=9400000030");
            var form = new JobSaveForm();
            form.setId(9400000030L);
            form.setNumber("verify-scheduler-one");
            form.setJobName("同名任务");
            form.setAppId(9400000020L);
            form.setJobClassName("example.Job");
            form.setCronExpression("0 0 3 * * ?");
            form.setVersion(0);
            form.setMutexKey("");
            var apps = org.mockito.Mockito.mock(sm.domain.sys.base.app.service.AppReferenceService.class);
            new JobTxService(jobMapper, apps, org.mockito.Mockito.mock(JobDefinitionValidator.class)).save(form);
            var updated = jobMapper.selectById(9400000030L);
            assertNull(updated.getMutexKey());
            assertNull(updated.getJobData());
            assertNull(updated.getDescription());
        });
    }

    @Test
    void existingTaskPreventsDeletingItsRequiredApplication() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed();
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("DELETE FROM t_sys_app WHERE id=9400000020"));
        });
    }

    @Test
    void dailyCountsUseHalfOpenBoundariesAndPreserveEveryStatus() {
        transaction.executeWithoutResult(transactionStatus -> {
            transactionStatus.setRollbackOnly();
            var start = java.time.LocalDateTime.of(2026, 12, 26, 0, 0);
            var end = start.plusDays(7);
            long identifier = 9400000100L;
            for (var time : List.of(start.minusNanos(1000), start, end.minusNanos(1000), end)) {
                for (String executionStatus : List.of("SUCCESS", "FAILED", "SKIPPED", "RUNNING", "UNKNOWN")) {
                    jdbc.update("INSERT INTO t_sys_job_log(id,job_id,job_name,start_time,status,domain_id,domain_name,app_id,app_name) VALUES (?,9400000030,'聚合边界',?,?,9400000010,'测试领域',9400000020,'测试应用')",
                            identifier++, time, executionStatus);
                }
            }
            var rows = logMapper.selectDailyCounts(start, end);
            assertEquals(10, rows.size());
            assertEquals(10, rows.stream().mapToLong(row -> row.getCount()).sum());
            assertTrue(rows.stream().allMatch(row -> row.getDate().equals(start.toLocalDate())
                    || row.getDate().equals(end.minusDays(1).toLocalDate())));
            for (String executionStatus : List.of("SUCCESS", "FAILED", "SKIPPED", "RUNNING", "UNKNOWN")) {
                assertEquals(2, rows.stream().filter(row -> executionStatus.equals(row.getStatus()))
                        .mapToLong(row -> row.getCount()).sum());
            }
        });
    }

    private void seed() {
        jdbc.update("INSERT INTO t_sys_domain(id,name,number) VALUES (9400000010,'原领域','verify-scheduler-old'),(9400000011,'新领域','verify-scheduler-new')");
        jdbc.update("INSERT INTO t_sys_app(id,name,number,icon,domain_id) VALUES (9400000020,'原应用','verify-scheduler-app','ClockCircleOutlined',9400000010)");
        jdbc.update("INSERT INTO t_sys_job(id,number,job_name,app_id,job_class_name,cron_expression,status) VALUES (9400000030,'verify-scheduler-one','同名任务',9400000020,'example.Job','0 0 3 * * ?','PAUSED'),(9400000031,'verify-scheduler-two','同名任务',9400000020,'example.Job','0 0 3 * * ?','PAUSED')");
    }

    private void insertExecution(Long id, Long domainId, String domainName, String appName) {
        jdbc.update("""
                INSERT INTO t_sys_job_log(id,job_id,job_name,start_time,status,domain_id,domain_name,app_id,app_name,instance_id,fire_instance_id)
                VALUES (?,9400000030,'执行时任务名',now(),'SUCCESS',?,?,9400000020,?,'scheduler-node',?)
                """, id, domainId, domainName, appName, "fire-" + id);
    }
}
