package sm.domain.sys.development.billdesign.mapper;

import java.util.List;
import java.util.Set;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.development.billdesign.model.vo.BillFieldAccessVO;

@Mapper
public interface BillFieldAccessMapper {
    record Grant(String fieldId, Long roleId, boolean writable) {
    }

    record Access(String objectKey, String fieldId, boolean readable, boolean writable) {
    }

    // 聚合必须保留没有命中任何有效角色的受管字段，不能用内连接把它们误当成未受管。
    @Select("""
        <script>
        SELECT policy.object_key, policy.field_id, bool_or(effective.role_id IS NOT NULL) AS readable, bool_or(effective.role_id IS NOT NULL AND policy.writable) AS writable
          FROM t_sys_bill_field_access policy
          LEFT JOIN v_sys_user_effective_role effective ON effective.role_id=policy.role_id AND effective.user_id=#{userId} AND effective.org_id=#{orgId}
         WHERE policy.object_key IN
         <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
         GROUP BY policy.object_key,policy.field_id
        </script>
        """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<Access> permissions(Set<String> keys, long orgId, long userId);

    @Select("<script>" + BillDesignMapper.REGISTERED + """
        AND design.object_key IN
        <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
        </script>
        """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<BillDesignMapper.RegisteredRelease> releases(@Param("keys") Set<String> keys);

    @Select("""
        SELECT release.definition FROM t_sys_bill_release release JOIN t_sys_bill_design design ON design.id=release.design_id
         WHERE design.object_key=#{objectKey} AND release.published_version=#{version}
        """)
    String historical(String objectKey, int version);

    @Select("SELECT id,name,number FROM t_sys_role ORDER BY number,id")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<BillFieldAccessVO.Role> roles();

    @Select("SELECT field_id,role_id,writable FROM t_sys_bill_field_access WHERE object_key=#{key} ORDER BY field_id,role_id")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<Grant> grants(String key);

    @Select("SELECT field_access_version FROM t_sys_bill_design WHERE object_key=#{key}")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    int version(String key);

    @Update("UPDATE t_sys_bill_design SET field_access_version=field_access_version+1 WHERE object_key=#{key} AND field_access_version=#{version} AND published_version=#{publishedVersion}")
    int advance(String key, int version, int publishedVersion);

    @Delete("DELETE FROM t_sys_bill_field_access WHERE object_key=#{key}")
    int clear(String key);

    @Insert("""
        <script>
        INSERT INTO t_sys_bill_field_access(object_key,field_id,role_id,writable) VALUES
        <foreach collection="grants" item="grant" separator=",">
            (#{key},#{grant.fieldId},#{grant.roleId},#{grant.writable})
        </foreach>
        </script>
        """)
    int add(@Param("key") String key, @Param("grants") List<Grant> grants);
}
