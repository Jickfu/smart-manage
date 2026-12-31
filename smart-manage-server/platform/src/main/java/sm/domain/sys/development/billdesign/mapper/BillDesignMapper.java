package sm.domain.sys.development.billdesign.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;

@Mapper
public interface BillDesignMapper extends BaseMapper<BillDesignEntity> {
    @Select("SELECT id, object_key,name,version,published_version FROM t_sys_bill_design ORDER BY update_time DESC,id")
    List<BillDesignEntity> summaries();

    @Select("SELECT definition FROM t_sys_bill_release WHERE design_id=#{id} AND published_version=#{version}")
    String release(long id, int version);

    record Published(String objectKey, int publishedVersion, String definition) {
    }

    String RELEASE_TABLES = """
        FROM t_sys_bill_design a JOIN t_sys_bill_release b
        ON b.design_id=a.id AND b.published_version=a.published_version
        JOIN t_sys_feature f ON f.id=a.feature_id AND f.feature_key=replace(a.object_key,'.','/')
        JOIN t_sys_app app ON app.id=f.app_id AND app.enabled AND app.number=split_part(a.object_key,'.',2)
        JOIN t_sys_domain domain ON domain.id=app.domain_id AND domain.enabled AND domain.number=split_part(a.object_key,'.',1)
        """;

    String PUBLISHED = "SELECT a.object_key,b.published_version,b.definition " + RELEASE_TABLES;

    @Select(PUBLISHED + " WHERE b.definition::jsonb #>> '{definition,workflowEnabled}'='true' ORDER BY a.object_key")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<Published> publishedWorkflows();

    // 关闭提交审批后已有流程仍归原单据。按当前登记的发布键定位，避免逐一解析历史快照。
    @Select("SELECT a.object_key " + RELEASE_TABLES + " WHERE starts_with(f.feature_key,#{featurePrefix})")
    List<String> boundWorkflowKeys(@Param("featurePrefix") String featurePrefix);

    record DeliveryOption(String objectKey, String name, int version, boolean changed, String objectKind, String referenceKeys) {
    }

    // 目录只投影正式定义的类型和直接引用。初版定义没有外层信封，业务对象键不含逗号。
    @Select("""
            SELECT a.object_key,b.name,b.published_version AS version,a.draft IS DISTINCT FROM b.definition AS changed,
                   CASE WHEN jsonb_typeof(b.definition::jsonb #> '{definition,masterData}')='object'
                        THEN 'MASTER_DATA' ELSE 'BILL' END AS object_kind,
                   (SELECT string_agg(DISTINCT ref #>> '{}', ',' ORDER BY ref #>> '{}')
                    FROM jsonb_path_query(coalesce(b.definition::jsonb->'definition', b.definition::jsonb),
                         '$.entities[*].fields[*].objectRef.objectKey') ref) AS reference_keys
            """ + RELEASE_TABLES
            + " WHERE f.source='PLUGIN' ORDER BY a.object_key")
    List<DeliveryOption> deliveryOptions();

    @Select(PUBLISHED + " WHERE a.object_key=#{objectKey}")
    // 同一业务事务也可能通过 JDBC 改变发布指针或应用状态，目录和操作授权必须重新读取。
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Published published(String objectKey);

    record Version(String objectKey, int publishedVersion) {
    }

    // 目录批量读取版本号，避免每条转换规则重复读取整份目标定义。
    @Select("<script>SELECT a.object_key,b.published_version " + RELEASE_TABLES
            + " WHERE a.object_key IN <foreach collection='keys' item='key' open='(' separator=',' close=')'>#{key}</foreach></script>")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<Version> publishedVersions(@Param("keys") Set<String> keys);

    @Select("SELECT b.published_version " + RELEASE_TABLES + " WHERE a.object_key=#{objectKey} FOR SHARE OF a")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Integer lockPublishedVersion(String objectKey);

    record PropertyConsumer(String objectKey, String property) {
    }

    // 下架公开属性前，要检查所有当前发布定义，应用暂时停用不能让依赖关系消失。
    @Select("""
        <script>
        SELECT DISTINCT design.object_key, attribute->>'id' AS property
          FROM t_sys_bill_design design
          JOIN t_sys_bill_release release ON release.design_id=design.id AND release.published_version=design.published_version
          CROSS JOIN LATERAL jsonb_path_query(coalesce(release.definition::jsonb->'definition',release.definition::jsonb),
                              '$.entities[*].fields[*].objectRef') ref
          CROSS JOIN LATERAL jsonb_path_query(ref, '$.properties[*]') attribute
         WHERE ref->>'objectKey'=#{objectKey} AND attribute->>'id' IN
        <foreach collection="properties" item="property" open="(" separator="," close=")">#{property}</foreach>
         ORDER BY design.object_key, property
        </script>
        """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<PropertyConsumer> propertyConsumers(@Param("objectKey") String objectKey, @Param("properties") List<String> properties);

    record ObjectSummary(String objectKey, String domain, String domainName, String app, String appName,
            String publishedName, Integer publishedVersion, boolean workflowEnabled, String masterData) {
    }

    // 设计草稿随时可能改名，列表只能读当前发布快照。代码定义按登记键匹配，不能误收其他普通菜单。
    @Select("""
        <script>
        SELECT replace(f.feature_key,'/','.') AS object_key, d.number AS domain, d.name AS domain_name,
               a.number AS app, a.name AS app_name, r.name AS published_name, r.published_version,
               coalesce(r.definition::jsonb #>> '{definition,workflowEnabled}', 'false')::boolean AS workflow_enabled,
               r.definition::jsonb #>> '{definition,masterData}' AS master_data
          FROM t_sys_feature f
          JOIN t_sys_app a ON a.id=f.app_id AND a.enabled
          JOIN t_sys_domain d ON d.id=a.domain_id AND d.enabled
          LEFT JOIN t_sys_bill_design b ON b.feature_id=f.id AND replace(b.object_key,'.','/')=f.feature_key
          LEFT JOIN t_sys_bill_release r ON r.design_id=b.id AND r.published_version=b.published_version
         WHERE d.number=split_part(f.feature_key,'/',1) AND a.number=split_part(f.feature_key,'/',2)
           AND (r.id IS NOT NULL
           <if test="!features.isEmpty()">
             OR f.feature_key IN
             <foreach collection="features" item="feature" open="(" separator="," close=")">#{feature}</foreach>
           </if>
           )
         ORDER BY d.seq,d.number,a.seq,a.number,coalesce(f.custom_seq,f.default_seq),f.feature_key
        </script>
        """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<ObjectSummary> objects(@Param("features") List<String> features);

    @Select("""
        SELECT EXISTS (
          SELECT 1 FROM t_sys_feature f
          JOIN t_sys_app a ON a.id=f.app_id AND a.enabled
          JOIN t_sys_domain d ON d.id=a.domain_id AND d.enabled
          WHERE f.feature_key=replace(#{key},'.','/') AND a.number=split_part(#{key},'.',2)
            AND d.number=split_part(#{key},'.',1)
            AND NOT EXISTS (SELECT 1 FROM t_sys_bill_design b WHERE b.object_key=#{key} AND b.published_version>0)
        )
        """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    boolean codeAvailable(String key);

    @Select("SELECT * FROM t_sys_bill_design WHERE object_key=#{objectKey}")
    BillDesignEntity find(String objectKey);

    @Select("SELECT * FROM t_sys_bill_design WHERE object_key=#{objectKey} FOR UPDATE")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    BillDesignEntity lockDesign(String objectKey);

    @Select("SELECT id FROM t_sys_bill_design WHERE object_key=#{objectKey} FOR UPDATE NOWAIT")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Long lockDelivery(String objectKey);
}
