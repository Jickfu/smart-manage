package sm.domain.sys.development.billdesign.service;

import java.util.Map;
import java.util.TreeMap;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.common.ApplicationUseGuard;
import sm.system.workflow.WorkflowReadiness;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 已上线应用的跨应用引用和审批占用不能随菜单一起隐藏。只检查正式版本，不把新草稿当成生效配置。 */
@Component
@RequiredArgsConstructor
class BillApplicationGuard implements ApplicationUseGuard {
    private final JdbcTemplate jdbc;
    private final BillDefinitionCodec codec;
    private final BillCatalogWriter catalog;
    private final BillObjectDefinitions definitions;
    private final BillPlugins plugins;
    private final BillReferences references;
    private final ObjectProvider<WorkflowReadiness> approvals;

    @Override
    public void verify(String application, boolean enable) {
        if (!enable) {
            checkUnused(application + ".");
            return;
        }
        var required = new TreeMap<String, Integer>();
        var releases = jdbc.query("""
                SELECT design.object_key,design.feature_id,design.published_version,release.definition
                  FROM t_sys_bill_design design LEFT JOIN t_sys_bill_release release
                    ON release.design_id=design.id AND release.published_version=design.published_version
                 WHERE starts_with(design.object_key,?) AND design.published_version>0 ORDER BY design.object_key
                """, (row, index) -> new Release(row.getString(1), row.getLong(2), row.getInt(3), row.getString(4)), application + ".");
        for (var release : releases) {
            check(release.definition() != null, "缺少已发布版本：" + release.key());
            var model = codec.read(release.definition());
            check(model.objectKey().equals(release.key()), "发布记录与对象键不一致：" + release.key());
            catalog.checkInstalled(model, catalog.application(release.key()), release.featureId());
            references.checkCategories(model, true);
            definitions.checkReferences(model, Map.of(), true);
            plugins.validate(model);
            if (model.workflowEnabled()) {
                required.put(release.key(), release.version());
            }
        }
        if (!required.isEmpty()) {
            var workflow = approvals.getIfAvailable();
            check(workflow != null, "存在必审单据，请先装配工作流");
            workflow.verify(required);
        }
    }

    private record Release(String key, long featureId, int version, String definition) {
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
