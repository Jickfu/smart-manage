package sm.domain.sys.development.common;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 单应用与领域批量开关共用资源检查。由目录命令先锁定要改变的目录行。 */
@Component
@RequiredArgsConstructor
public class ApplicationUseCheck {
    private final JdbcClient jdbc;
    private final ObjectProvider<ApplicationUseGuard> guards;

    public void verify(String application, boolean enable) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("应用上下线检查需要目录事务");
        }
        guards.orderedStream().forEach(guard -> guard.verify(application, enable));
    }

    /** 领域切换后在同一事务检查，保证同批次的应用按最终状态互相解析。检查失败回滚整批。 */
    public void verifyDomains(List<Long> ids, boolean enable) {
        if (ids.isEmpty()) {
            return;
        }
        var applications = jdbc.sql("""
                SELECT domain.number || '.' || app.number
                  FROM t_sys_domain domain JOIN t_sys_app app ON app.domain_id=domain.id
                 WHERE domain.id IN (:ids) AND app.enabled ORDER BY app.id
                """).param("ids", ids).query(String.class).list();
        applications.forEach(application -> verify(application, enable));
    }
}
