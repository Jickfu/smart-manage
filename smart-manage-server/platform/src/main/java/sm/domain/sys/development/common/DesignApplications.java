package sm.domain.sys.development.common;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 开发目录允许设计未上线的受管应用。运行目录仍只接受已启用的应用和领域。 */
public final class DesignApplications {
    public static final String NUMBER_PATTERN = "[a-z][a-z0-9_]{0,39}";
    private static final String DIRECTORY = """
         FROM t_sys_app a JOIN t_sys_domain b ON b.id=a.domain_id
         LEFT JOIN t_sys_app_development development ON development.app_id=a.id
         WHERE b.enabled AND (a.enabled OR development.app_id IS NOT NULL)
        """;

    /** 单据与报表共用页面命名空间，保留工作台内建路径和对象原型属性。 */
    public static boolean pageKey(String key) {
        if (key == null || !key.matches(NUMBER_PATTERN + "\\." + NUMBER_PATTERN + "\\.[a-z][a-z0-9_]{0,29}")) {
            return false;
        }
        String number = key.substring(key.lastIndexOf('.') + 1);
        return number.matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*") && !java.util.Set.of("home", "edit", "constructor", "prototype").contains(number);
    }

    private DesignApplications() {
    }

    public record Application(String domain, String domainName, String app, String appName, long id, long domainId, boolean managed, boolean enabled, boolean launched, int version) {
    }

    public static List<Application> list(JdbcTemplate jdbc) {
        return jdbc.query("SELECT b.number,b.name,a.number,a.name,a.id,b.id,development.app_id IS NOT NULL,a.enabled,development.first_online_time IS NOT NULL,a.version" + DIRECTORY + " ORDER BY b.seq,b.number,a.seq,a.number",
                (row, index) -> new Application(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getLong(5), row.getLong(6), row.getBoolean(7), row.getBoolean(8), row.getBoolean(9), row.getInt(10)))
                .stream().filter(item -> item.domain().matches(NUMBER_PATTERN) && item.app().matches(NUMBER_PATTERN)).toList();
    }

    public static long require(JdbcTemplate jdbc, String domain, String app, boolean lock) {
        if (!domain.matches(NUMBER_PATTERN) || !app.matches(NUMBER_PATTERN)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择有效的领域和应用");
        }
        // 写事务先锁领域，再锁所属应用。开发登记仅作可见性判断，不参与行锁。
        String lockClause = lock ? " FOR SHARE" : "";
        var ids = jdbc.queryForList("""
                SELECT application.id FROM t_sys_app application
                 WHERE application.domain_id=(SELECT id FROM t_sys_domain WHERE number=? AND enabled%s)
                   AND application.number=?
                   AND (application.enabled OR EXISTS (
                       SELECT 1 FROM t_sys_app_development development WHERE development.app_id=application.id
                   ))%s
                """.formatted(lockClause, lockClause), Long.class, domain, app);
        if (ids.size() != 1) {
            throw new BizException(ResultEnum.PARAM_ERROR, "应用或所属领域不存在或未启用");
        }
        return ids.getFirst();
    }
}
