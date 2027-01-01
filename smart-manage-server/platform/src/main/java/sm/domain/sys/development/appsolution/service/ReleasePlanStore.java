package sm.domain.sys.development.appsolution.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Status;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Summary;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

/** 每个计划只由创建者维护。执行回执独立保存，失败后修改计划不影响同请求的重放。 */
@Component
@RequiredArgsConstructor
class ReleasePlanStore {
    private final JdbcTemplate jdbc;
    private final CurrentUserContext user;
    private final JsonMapper json;

    record Stored(ApplicationReleaseVO view, String evidence) {
    }

    List<Summary> list(String application) {
        return jdbc.query("""
            SELECT plan.id,plan.version,details.mode,plan.application,details.target,details.name,
                   plan.status,plan.update_time,json_array_length(details.items)
              FROM t_sys_application_release_plan plan
              CROSS JOIN LATERAL json_to_record(plan.content::json) AS details(mode text,target text,name text,items json)
             WHERE plan.application=? AND plan.owner_id=?
             ORDER BY plan.update_time DESC,plan.id DESC
            """, (row, index) -> new Summary(row.getLong(1), row.getInt(2), Mode.valueOf(row.getString(3)), row.getString(4), row.getString(5), row.getString(6),
                Status.valueOf(row.getString(7)), row.getTimestamp(8).toLocalDateTime(), row.getInt(9)), application, user.getUserId());
    }

    Stored get(Long id, boolean lock) {
        var rows = jdbc.query("SELECT content,evidence FROM t_sys_application_release_plan WHERE id=? AND owner_id=?" + (lock ? " FOR UPDATE" : ""),
                (row, index) -> new Stored(json.readValue(row.getString(1), ApplicationReleaseVO.class), row.getString(2)), id, user.getUserId());
        check(rows.size() == 1, "发布计划不存在或不可访问");
        return rows.getFirst();
    }

    ApplicationReleaseVO put(ApplicationReleaseVO plan, String evidence) {
        var body = json.writeValueAsString(plan);
        if (plan.version() == 1) {
            jdbc.update("""
                INSERT INTO t_sys_application_release_plan(id,application,owner_id,version,status,content) VALUES (?,?,?,1,?,?)
                """, plan.id(), plan.application(), user.getUserId(), plan.status().name(), body);
        } else {
            current(jdbc.update("""
                UPDATE t_sys_application_release_plan SET version=?,status=?,content=?,evidence=?,update_time=localtimestamp
                 WHERE id=? AND owner_id=? AND version=? AND status<>'SUCCESS'
                """, plan.version(), plan.status().name(), body, evidence, plan.id(), user.getUserId(), plan.version() - 1) == 1);
        }
        return plan;
    }

    ApplicationReleaseVO prior(ApplicationReleaseForm.Execute form) {
        var rows = jdbc.query("SELECT plan_id,version,receipt FROM t_sys_application_release_run WHERE request_id=?", (row, index) -> {
            check(row.getLong(1) == form.id() && row.getInt(2) == form.version(), "请求号与计划或版本不一致");
            return json.readValue(row.getString(3), ApplicationReleaseVO.class);
        }, form.requestId());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    ApplicationReleaseVO finish(ApplicationReleaseForm.Execute form, ApplicationReleaseVO result) {
        put(result, null);
        jdbc.update("""
            INSERT INTO t_sys_application_release_run(request_id,plan_id,version,receipt) VALUES (?,?,?,?)
            """, form.requestId(), form.id(), form.version(), json.writeValueAsString(result));
        return result;
    }
}
