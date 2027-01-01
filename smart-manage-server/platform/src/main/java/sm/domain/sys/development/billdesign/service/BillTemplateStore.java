package sm.domain.sys.development.billdesign.service;

import java.util.Arrays;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.model.form.BillTemplateForms;
import sm.domain.sys.development.billdesign.model.vo.BillTemplateVO;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

/** 目录的并发版本与模板不可变发布版本分离。只引用单据的发布快照，不保留来源草稿。 */
@Component
@RequiredArgsConstructor
class BillTemplateStore {
    private final JdbcTemplate jdbc;
    private final CurrentUserContext user;

    record Template(String sourceKey, String coverage, int revision, boolean enabled) {
    }

    record Origin(String sourceKey, int publishedVersion, String number, Integer adopted, Integer pending) {
    }

    record Release(long id, String definition) {
    }

    List<BillTemplateVO> list() {
        return jdbc.query("""
            SELECT template.number, template.name, template.description, template.coverage, template.source_key,
                   CASE WHEN jsonb_typeof(release.definition::jsonb #> '{definition,masterData}')='object' THEN 'MASTER_DATA' ELSE 'BILL' END,
                   template.revision, release.published_version, template.enabled, template.version,
                   (SELECT string_agg(design.object_key, ',' ORDER BY design.object_key)
                      FROM t_sys_bill_design_origin origin JOIN t_sys_bill_design design ON design.id=origin.design_id
                     WHERE origin.template_number=template.number)
              FROM t_sys_bill_template template
              JOIN t_sys_bill_template_version snapshot ON snapshot.number=template.number AND snapshot.revision=template.revision
              JOIN t_sys_bill_release release ON release.id=snapshot.release_id
             ORDER BY template.update_time DESC, template.number
            """, (row, index) -> new BillTemplateVO(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5),
                row.getString(6), row.getInt(7), row.getInt(8), row.getBoolean(9), row.getInt(10),
                row.getString(11) == null ? List.of() : Arrays.asList(row.getString(11).split(","))));
    }

    Template lock(String number) {
        var items = jdbc.query("""
            SELECT source_key,coverage,revision,enabled FROM t_sys_bill_template WHERE number=? FOR SHARE
            """, (row, index) -> new Template(row.getString(1), row.getString(2), row.getInt(3), row.getBoolean(4)), number);
        check(items.size() == 1, "业务模板不存在");
        return items.getFirst();
    }

    Release release(String number, int revision) {
        var items = jdbc.query("""
            SELECT release.id, release.definition
              FROM t_sys_bill_template_version snapshot JOIN t_sys_bill_release release ON release.id=snapshot.release_id
             WHERE snapshot.number=? AND snapshot.revision=?
            """, (row, index) -> new Release(row.getLong(1), row.getString(2)), number, revision);
        check(items.size() == 1, "所选模板版本不存在");
        return items.getFirst();
    }

    Origin origin(long id) {
        return jdbc.query("""
            SELECT source.object_key, release.published_version, origin.template_number, origin.adopted_revision, origin.pending_revision
              FROM t_sys_bill_design_origin origin
              JOIN t_sys_bill_release release ON release.id=origin.source_release_id
              JOIN t_sys_bill_design source ON source.id=release.design_id
             WHERE origin.design_id=?
            """, (row, index) -> new Origin(row.getString(1), row.getInt(2), row.getString(3), row.getObject(4, Integer.class), row.getObject(5, Integer.class)), id)
                .stream().findFirst().orElse(null);
    }

    void publish(BillTemplateForms.Publish form, long releaseId) {
        if (form.version() == null) {
            check(jdbc.update("""
                INSERT INTO t_sys_bill_template(number,name,source_key,coverage,description,revision,update_user)
                VALUES(?,?,?,?,?,1,?) ON CONFLICT(number) DO NOTHING
                """, form.number(), form.name(), form.sourceKey(), form.coverage(), form.description(), user.getUserId()) == 1, "模板编码已存在");
        } else {
            current(jdbc.update("""
                UPDATE t_sys_bill_template SET name=?,coverage=?,description=?,revision=revision+1,version=version+1,update_time=now(),update_user=?
                 WHERE number=? AND version=? AND source_key=? AND enabled
                """, form.name(), form.coverage(), form.description(), user.getUserId(), form.number(), form.version(), form.sourceKey()) == 1);
        }
        check(jdbc.update("""
            INSERT INTO t_sys_bill_template_version(number,revision,release_id,create_user)
            SELECT number,revision,?,? FROM t_sys_bill_template WHERE number=? ON CONFLICT(number,release_id) DO NOTHING
            """, releaseId, user.getUserId(), form.number()) == 1, "当前单据发布版已登记到此模板，请先发布新的单据版本");
    }

    void status(BillTemplateForms.Status form) {
        current(jdbc.update("""
            UPDATE t_sys_bill_template SET enabled=?,version=version+1,update_time=now(),update_user=?
             WHERE number=? AND version=? AND enabled<>?
            """, form.enabled(), user.getUserId(), form.number(), form.version(), form.enabled()) == 1);
    }

    void record(long designId, long releaseId, BillTemplateForms.Source source) {
        current(jdbc.update("""
            INSERT INTO t_sys_bill_design_origin(design_id,source_release_id,template_number,pending_revision) VALUES(?,?,?,?)
            """, designId, releaseId, source.number(), source.number() == null ? null : source.revision()) == 1);
    }

    void stage(long id, int revision) {
        // 调用方已锁定目标设计并推进草稿版本；同一个目标只允许保留一个待发布版本。
        current(jdbc.update("""
            UPDATE t_sys_bill_design_origin SET pending_revision=? WHERE design_id=? AND pending_revision IS NULL AND adopted_revision<?
            """, revision, id, revision) == 1);
    }

    void adoptPending(long id) {
        // 设计是并发根，锁住目标设计后只有挂起的模板版本能推进。普通设计及独立副本应影响零行。
        jdbc.update("""
            UPDATE t_sys_bill_design_origin SET adopted_revision=pending_revision,pending_revision=NULL
             WHERE design_id=? AND pending_revision IS NOT NULL
            """, id);
    }
}
