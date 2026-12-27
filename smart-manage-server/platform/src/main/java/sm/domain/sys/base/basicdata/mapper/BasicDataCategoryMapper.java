package sm.domain.sys.base.basicdata.mapper;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.basicdata.model.entity.BasicDataCategoryEntity;

@Mapper
public interface BasicDataCategoryMapper extends BaseMapper<BasicDataCategoryEntity> {
    /** 将分类行作为整棵基础数据树的事务互斥点。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT * FROM t_sys_basic_data_category WHERE id = #{id} FOR UPDATE")
    BasicDataCategoryEntity selectForUpdate(@Param("id") Long id);

    /** 批量启停与树写入使用同一个分类锁。按分类 ID 升序锁定，等待后再重新读取节点版本。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            <script>
            SELECT a.* FROM t_sys_basic_data_category a
            WHERE a.id IN (
                SELECT b.category_id FROM t_sys_basic_data_item b WHERE b.id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            )
            ORDER BY a.id FOR UPDATE
            </script>
            """)
    List<BasicDataCategoryEntity> lockItemCategories(@Param("ids") Collection<Long> ids);
}
