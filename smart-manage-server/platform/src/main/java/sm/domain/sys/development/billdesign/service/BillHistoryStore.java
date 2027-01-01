package sm.domain.sys.development.billdesign.service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillHistoryForm;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

/** 快照与来源在同一对象内解析。历史记录只保存合入事实，不能改变发布指针或替代不可变定义。 */
@Component
@RequiredArgsConstructor
class BillHistoryStore {
    private final JdbcTemplate jdbc;
    private final BillDesignMapper mapper;
    private final BillDefinitionCodec codec;
    private final CurrentUserContext user;
    private final JsonMapper json;

    BillDesignEntity design(String objectKey) {
        var design = mapper.find(objectKey);
        check(design != null, "设计稿不存在");
        return design;
    }

    BillDefinitionForm snapshot(BillDesignEntity design, Integer sourceVersion) {
        check(sourceVersion != null && sourceVersion > 0 && sourceVersion <= design.getPublishedVersion(), "请选择当前对象的发布版本");
        String text = mapper.release(design.getId(), sourceVersion);
        check(text != null, "所选历史版本不存在，请刷新后重试");
        var result = codec.read(text);
        check(design.getObjectKey().equals(result.objectKey()), "历史快照的对象键不匹配");
        return result;
    }

    BillHistoryVO history(String key) {
        // 一次读取生效指针和各发布周期的来源。未发布对象也要返回真实的草稿修订号。
        var rows = jdbc.query("""
                WITH design AS (
                    SELECT id,object_key,version,published_version FROM t_sys_bill_design WHERE object_key=?
                ), origins AS (
                    SELECT base_version, string_agg(DISTINCT source_version::text, ',') AS versions
                      FROM t_sys_bill_restore r JOIN design d ON r.design_id=d.id
                     GROUP BY base_version
                )
                SELECT d.version, d.published_version, draft.versions, r.published_version, r.name,
                       publisher.name, r.create_time, prior.versions,
                       CASE WHEN installed.lineage IS NOT NULL AND r.published_version<=member.local_version THEN '方案托管'
                            WHEN prior.versions IS NOT NULL THEN '历史合入'
                            WHEN r.published_version=1 AND origin.template_number IS NOT NULL THEN '业务模板'
                            WHEN r.published_version=1 AND origin.source_release_id IS NOT NULL THEN '独立复制'
                            ELSE '设计发布' END
                  FROM design d
                  LEFT JOIN t_sys_bill_release r ON r.design_id=d.id AND r.published_version<=d.published_version
                  LEFT JOIN t_sys_user publisher ON publisher.id=r.create_user
                  LEFT JOIN t_sys_bill_design_origin origin ON origin.design_id=d.id
                  LEFT JOIN t_sys_app_solution_member member ON member.kind='BILL' AND member.resource_key=d.object_key
                  -- 来源库打包也写入成员基线，只有目标库的安装指针才能证明方案托管。方案不能接管已有同码资源。
                  LEFT JOIN t_sys_app_solution_install installed ON installed.lineage=member.lineage
                  LEFT JOIN origins draft ON draft.base_version=d.published_version
                  LEFT JOIN origins prior ON prior.base_version=r.published_version-1
                 ORDER BY r.published_version DESC
                """, (row, index) -> new Summary(row.getInt(1), row.getInt(2), row.getString(3),
                row.getObject(4) == null
                        ? null
                        : new BillHistoryVO.Entry(row.getInt(4), row.getString(5), row.getString(6),
                                row.getObject(7, LocalDateTime.class), row.getString(9), versions(row.getString(8)))),
                key);
        check(!rows.isEmpty(), "设计稿不存在");
        var first = rows.getFirst();
        return new BillHistoryVO(first.version(), first.publishedVersion(), versions(first.sources()),
                first.entry() == null ? List.of() : rows.stream().map(Summary::entry).toList());
    }

    private record Summary(int version, int publishedVersion, String sources, BillHistoryVO.Entry entry) {
    }

    private static List<Integer> versions(String text) {
        return text == null ? List.of() : Arrays.stream(text.split(",")).map(Integer::valueOf).sorted().toList();
    }

    void record(BillDesignEntity saved, BillHistoryForm request) {
        current(jdbc.update("""
                INSERT INTO t_sys_bill_restore(design_id,draft_version,base_version,source_version,paths,create_user)
                VALUES(?,?,?,?,?::jsonb,?)
                """, saved.getId(), saved.getVersion(), request.publishedVersion(), request.sourceVersion(),
                json.writeValueAsString(request.paths()), user.getUserId()) == 1);
    }
}
