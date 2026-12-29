package sm.domain.sys.development.billdesign.mapper;

import java.util.List;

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

    record Published(int publishedVersion, String definition) {
    }

    @Select("""
        SELECT b.published_version,b.definition
        FROM t_sys_bill_design a JOIN t_sys_bill_release b
        ON b.design_id=a.id AND b.published_version=a.published_version
        JOIN t_sys_feature f ON f.id=a.feature_id AND f.feature_key=replace(a.object_key,'.','/')
        JOIN t_sys_app app ON app.id=f.app_id AND app.enabled AND app.number=split_part(a.object_key,'.',2)
        JOIN t_sys_domain domain ON domain.id=app.domain_id AND domain.enabled AND domain.number=split_part(a.object_key,'.',1)
        WHERE a.object_key=#{objectKey}
        """)
    // 同一业务事务也可能通过 JDBC 改变发布指针或应用状态，目录和操作授权必须重新读取。
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Published published(String objectKey);

    record ObjectSummary(String objectKey, String domain, String domainName, String app, String appName,
            String publishedName, Integer publishedVersion) {
    }

    // 设计草稿随时可能改名，列表只能读当前发布快照。代码定义按登记键匹配，不能误收其他普通菜单。
    @Select("""
        <script>
        SELECT replace(f.feature_key,'/','.') AS object_key, d.number AS domain, d.name AS domain_name,
               a.number AS app, a.name AS app_name, r.name AS published_name, r.published_version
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
    BillDesignEntity lockDesign(String objectKey);
}
