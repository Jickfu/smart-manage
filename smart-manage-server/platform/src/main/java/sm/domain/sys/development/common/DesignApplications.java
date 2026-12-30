package sm.domain.sys.development.common;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 可设计应用以启用的目录为准，未创建业务对象的空应用也列入。 */
public final class DesignApplications {
    public static final String NUMBER_PATTERN = "[a-z][a-z0-9_]{0,39}";
    private static final String ACTIVE = " FROM t_sys_app a JOIN t_sys_domain b ON b.id=a.domain_id WHERE a.enabled AND b.enabled";

    private DesignApplications() {
    }

    public record Application(String domain, String domainName, String app, String appName) {
    }

    public static List<Application> list(JdbcTemplate jdbc) {
        return jdbc.query("SELECT b.number,b.name,a.number,a.name" + ACTIVE + " ORDER BY b.seq,b.number,a.seq,a.number",
                (row, index) -> new Application(row.getString(1), row.getString(2), row.getString(3), row.getString(4)))
                .stream().filter(item -> item.domain().matches(NUMBER_PATTERN) && item.app().matches(NUMBER_PATTERN)).toList();
    }

    public static long require(JdbcTemplate jdbc, String domain, String app, boolean lock) {
        if (!domain.matches(NUMBER_PATTERN) || !app.matches(NUMBER_PATTERN)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择有效的领域和应用");
        }
        // 写事务同时锁定领域和应用，避免在核对归属后目录被停用或应用转属。
        var ids = jdbc.queryForList("SELECT a.id" + ACTIVE + " AND a.number=? AND b.number=?" + (lock ? " FOR SHARE" : ""), Long.class, app, domain);
        if (ids.size() != 1) {
            throw new BizException(ResultEnum.PARAM_ERROR, "应用或所属领域不存在或未启用");
        }
        return ids.getFirst();
    }
}
