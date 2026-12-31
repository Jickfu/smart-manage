package sm.domain.sys.development.billdesign.service;

import java.util.TreeMap;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.common.ApplicationUseGuard;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 已上线应用的跨应用引用和审批占用不能随菜单一起隐藏。只检查正式版本，不把新草稿当成生效配置。 */
@Component
@RequiredArgsConstructor
class BillApplicationGuard implements ApplicationUseGuard {
    private final JdbcTemplate jdbc;
    private final BillDesignMapper designs;
    private final BillReleaseChecks checks;
    private final BillWorkflowReadiness workflows;

    @Override
    public void verify(String application, boolean enable) {
        if (!enable) {
            checkUnused(application + ".");
            return;
        }
        var required = new TreeMap<String, Integer>();
        for (var release : designs.registeredReleases(application + ".")) {
            var confirmed = checks.inspect(release, true);
            check(confirmed.numberReady(), "请先绑定可用的编号规则：" + release.key());
            check(confirmed.attachmentReady(), "附件服务或对象授权未登记：" + release.key());
            if (confirmed.model().workflowEnabled()) {
                required.put(release.key(), release.version());
            }
        }
        // 多个必审单据按业务键顺序锁定方案，复核各流程实际冻结的服务版本。
        required.forEach(workflows::verify);
    }

    private void checkUnused(String prefix) {
        var occupied = jdbc.queryForList("""
                SELECT object_key FROM t_sys_bill_approval WHERE starts_with(object_key,?) AND outcome IS NULL
                UNION SELECT target_key FROM t_sys_bill_approval_target WHERE starts_with(target_key,?) ORDER BY 1
                """, String.class, prefix, prefix);
        check(occupied.isEmpty(), "仍有在途审批或待执行的转换，请先办结：" + String.join("、", occupied));

        var consumers = jdbc.queryForList("""
                SELECT design.object_key FROM t_sys_bill_design design
                  JOIN t_sys_bill_release release ON release.design_id=design.id AND release.published_version=design.published_version
                  JOIN t_sys_feature feature ON feature.id=design.feature_id
                  JOIN t_sys_app app ON app.id=feature.app_id AND app.enabled
                  JOIN t_sys_domain domain ON domain.id=app.domain_id AND domain.enabled
                 WHERE NOT starts_with(design.object_key,?) AND EXISTS (
                     SELECT 1 FROM jsonb_path_query(coalesce(release.definition::jsonb->'definition',release.definition::jsonb),
                             '$.entities[*].fields[*].objectRef.objectKey') dependency
                      WHERE starts_with(dependency #>> '{}',?)
                 ) ORDER BY design.object_key
                """, String.class, prefix, prefix);
        check(consumers.isEmpty(), "仍有其他应用的已发布对象引用本应用：" + String.join("、", consumers));
    }
}
