package sm.domain.sys.development.billdesign.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

/** 仅投影当前发布指针的资源字段。下线后保留原有规则和附件的受信授权入口。 */
@Mapper
public interface BillResourceMapper {
    record Resource(long id, String objectKey, String name, boolean enabled, boolean attachments, String actions) {
    }

    String RESOURCES = """
            SELECT design.id,design.object_key,release.name,app.enabled AND domain.enabled AS enabled,
                   jsonb_typeof(doc.model->'attachments') IS NOT DISTINCT FROM 'object' AS attachments,
                   (SELECT string_agg(action,',') FROM jsonb_array_elements_text(doc.model #> '{dataPolicy,actions}') action) AS actions
              FROM t_sys_bill_design design
              JOIN t_sys_bill_release release ON release.design_id=design.id AND release.published_version=design.published_version
              JOIN t_sys_app app ON app.number=split_part(design.object_key,'.',2)
              JOIN t_sys_domain domain ON domain.id=app.domain_id AND domain.number=split_part(design.object_key,'.',1)
              JOIN t_sys_feature feature ON feature.id=design.feature_id AND feature.app_id=app.id
                   AND feature.feature_key=replace(design.object_key,'.','/') AND feature.source='PLUGIN'
              CROSS JOIN LATERAL (SELECT release.definition::jsonb->'definition' AS model) doc
             WHERE (jsonb_typeof(doc.model->'attachments')='object' OR jsonb_typeof(doc.model->'dataPolicy')='object')
            """;

    @Select(RESOURCES + " AND design.object_key=#{key}")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Resource resource(String key);

    @Select(RESOURCES + " ORDER BY design.object_key")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<Resource> resources();
}
