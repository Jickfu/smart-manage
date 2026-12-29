package sm.domain.sys.development.billconversion.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
    BillConversionEntity lock(long id);

    @Select("SELECT name=#{name} AND definition=#{draft} FROM t_sys_bill_conversion_release WHERE rule_id=#{id} AND published_version=#{publishedVersion}")
    Boolean matchesRelease(BillConversionEntity entity);

    @Insert("""
        INSERT INTO t_sys_bill_conversion_release (id,rule_id,published_version,name,definition,create_user)
        VALUES (#{id},#{rule.id},#{rule.publishedVersion},#{rule.name},#{rule.draft},#{userId})
        """)
    void release(long id, BillConversionEntity rule, long userId);
}
