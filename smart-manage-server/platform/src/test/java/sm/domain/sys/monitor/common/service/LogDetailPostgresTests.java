package sm.domain.sys.monitor.common.service;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.monitor.loginlog.converter.LoginLogConverter;
import sm.domain.sys.monitor.loginlog.mapper.LoginLogMapper;
import sm.domain.sys.monitor.loginlog.service.LoginLogService;
import sm.domain.sys.monitor.operatelog.converter.OperateLogConverter;
import sm.domain.sys.monitor.operatelog.mapper.OperateLogMapper;
import sm.domain.sys.monitor.operatelog.service.OperateLogService;
import sm.domain.sys.monitor.script.converter.ScriptConverter;
import sm.domain.sys.monitor.script.mapper.ScriptLogMapper;
import sm.domain.sys.monitor.script.service.ScriptService;
import sm.domain.sys.monitor.sql.converter.SqlLogConverter;
import sm.domain.sys.monitor.sql.mapper.SqlLogMapper;
import sm.domain.sys.monitor.sql.service.SqlService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 桌面端详情传秒级时间，真实库同时验证最后一微秒、相邻月和错误 ID。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class LogDetailPostgresTests {
    @Test
    void detailReadsOnlyTheSuppliedIdAndSecond() throws Exception {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(LoginLogMapper.class);
        configuration.addMapper(OperateLogMapper.class);
        configuration.addMapper(SqlLogMapper.class);
        configuration.addMapper(ScriptLogMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(configuration);
        var session = new SqlSessionTemplate(factory.getObject());
        var login = new LoginLogService(session.getMapper(LoginLogMapper.class), Mappers.getMapper(LoginLogConverter.class));
        var operate = new OperateLogService(session.getMapper(OperateLogMapper.class), Mappers.getMapper(OperateLogConverter.class));
        var sql = new SqlService(session.getMapper(SqlLogMapper.class), null, null, Mappers.getMapper(SqlLogConverter.class), null, null, null);
        var script = new ScriptService(null, session.getMapper(ScriptLogMapper.class), null, null, null, null, null, Mappers.getMapper(ScriptConverter.class), null, null, null, null);
        var jdbc = new JdbcTemplate(source);
        new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            long id = -9_701_025L;
            LocalDateTime nextMonth = jdbc.queryForObject("SELECT date_trunc('month', LOCALTIMESTAMP) + interval '1 month'", LocalDateTime.class);
            LocalDateTime time = nextMonth.minusNanos(1000);
            LocalDateTime second = time.withNano(0);
            jdbc.update("INSERT INTO t_sys_login_log(id,event_type,create_time) VALUES (?,'LOGIN_SUCCESS',?)", id, time);
            jdbc.update("INSERT INTO t_sys_operate_log(id,create_time) VALUES (?,?)", id, time);
            jdbc.update("INSERT INTO t_sys_sql_log(request_id,id,sql_text,result_type,create_time) VALUES (gen_random_uuid()::text,?,'select 1','QUERY',?)", id, time);
            jdbc.update("INSERT INTO t_sys_script_log(request_id,id,script_content,transaction_mode,execute_status,transaction_result,create_time) VALUES (gen_random_uuid()::text,?,'return 1','ATOMIC','SUCCESS','COMMITTED',?)", id, time);

            assertEquals(time, login.detail(id, second).getCreateTime());
            assertEquals(time, operate.detail(id, second).getCreateTime());
            assertEquals(time, sql.detail(id, second).getCreateTime());
            assertEquals(time, script.logDetail(id, second).getCreateTime());
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> login.detail(id, nextMonth)).getCode());
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> operate.detail(id, nextMonth)).getCode());
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> sql.detail(id, nextMonth)).getCode());
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> script.logDetail(id, nextMonth)).getCode());
            assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> login.detail(id - 1, second)).getCode());
        });
    }
}
