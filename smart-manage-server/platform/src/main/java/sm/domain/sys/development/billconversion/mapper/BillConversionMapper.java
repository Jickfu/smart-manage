package sm.domain.sys.development.billconversion.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billconversion.model.entity.BillConversionEntity;
import sm.domain.sys.development.billconversion.model.form.ConversionPageForm;
import sm.domain.sys.development.billconversion.model.vo.ConversionPageVO;

@Mapper
public interface BillConversionMapper extends BaseMapper<BillConversionEntity> {
    @Select("""
        <script>
        SELECT id,number,name,version,published_version,changed,source_key,target_key,source_version,target_version
        FROM t_sys_bill_conversion
        <where>
          <if test="query.keyword != null and query.keyword != ''">
            AND (strpos(lower(number),lower(#{query.keyword})) > 0 OR strpos(lower(name),lower(#{query.keyword})) > 0)
          </if>
          <if test="query.domain != null and query.domain != ''">AND split_part(source_key,'.',1)=#{query.domain}</if>
          <if test="query.app != null and query.app != ''">AND split_part(source_key,'.',2)=#{query.app}</if>
          <if test="query.sourceKey != null and query.sourceKey != ''">AND source_key=#{query.sourceKey}</if>
          <if test="query.targetKey != null and query.targetKey != ''">AND target_key=#{query.targetKey}</if>
        </where>
        ORDER BY update_time DESC,id DESC
        </script>
        """)
    Page<BillConversionEntity> summaries(Page<BillConversionEntity> page, @Param("query") ConversionPageForm query);

    @Select("SELECT DISTINCT source_key,target_key FROM t_sys_bill_conversion ORDER BY source_key,target_key")
    List<ConversionPageVO.Route> routes();

    @Select("SELECT * FROM t_sys_bill_conversion WHERE id=#{id} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    BillConversionEntity lock(long id);

    /** 首次安装还没有规则行，用同一事务锁与设计器新建互斥。 */
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('bill-conversion:' || #{number}, 0))")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int reserve(String number);

    @Select("SELECT * FROM t_sys_bill_conversion WHERE number=#{number} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    BillConversionEntity lockByNumber(String number);

    @Select("SELECT * FROM t_sys_bill_conversion WHERE number=#{number}")
    BillConversionEntity draftByNumber(String number);

    // 草稿可能已经改名、改绑了新单据版本。下发的资源清单只描述发布时采用的定义。
    @Select("""
        SELECT rule.number,release.name,rule.source_key,rule.target_key,
               (release.definition::jsonb #>> '{rule,source,version}')::integer AS source_version,
               (release.definition::jsonb #>> '{rule,target,version}')::integer AS target_version,
               release.published_version AS version,rule.changed,
               CASE WHEN release.definition::jsonb #>> '{source,definitionSource}'='CODE' THEN rule.source_key
                    WHEN release.definition::jsonb #>> '{target,definitionSource}'='CODE' THEN rule.target_key END AS code_key
        FROM t_sys_bill_conversion rule
        JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id AND release.published_version=rule.published_version
        WHERE release.definition::jsonb #>> '{source,definitionSource}'='METADATA'
           OR release.definition::jsonb #>> '{target,definitionSource}'='METADATA'
        ORDER BY rule.number
        """)
    List<ConversionDelivery.Item> published();

    record Publication(String number, String name, String sourceKey, String targetKey, int publishedVersion, boolean changed, String definition) {
    }

    @Select("""
        SELECT rule.number,coalesce(release.name,rule.name) AS name,rule.source_key,rule.target_key,
               rule.published_version,rule.changed,release.definition
        FROM t_sys_bill_conversion rule
        LEFT JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id AND release.published_version=rule.published_version
        WHERE rule.number=#{number}
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Publication publication(String number);

    @Select("""
        <script>
        SELECT number FROM t_sys_bill_conversion WHERE published_version>0 AND
        (source_key IN <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
          OR target_key IN <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>)
        ORDER BY number
        </script>
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<String> affected(@Param("keys") Set<String> keys);

    @Select("SELECT name=#{name} AND definition=#{draft} FROM t_sys_bill_conversion_release WHERE rule_id=#{id} AND published_version=#{publishedVersion}")
    Boolean matchesRelease(BillConversionEntity entity);

    @Insert("""
        INSERT INTO t_sys_bill_conversion_release (id,rule_id,published_version,name,definition,create_user)
        VALUES (#{id},#{rule.id},#{rule.publishedVersion},#{rule.name},#{rule.draft},#{userId})
        """)
    void release(long id, BillConversionEntity rule, long userId);
}
