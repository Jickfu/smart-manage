package sm.domain.sys.development.appsolution.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;

@Mapper
public interface AppSolutionMapper extends BaseMapper<AppSolutionEntity> {
    @Select("""
        <script>
        SELECT id,number,name,application,latest,version,update_time FROM t_sys_app_solution
        <where>
          <if test="application != null">application=#{application}</if>
          <if test="keyword != ''">
            AND (strpos(lower(name),lower(#{keyword})) > 0 OR strpos(number,lower(#{keyword})) > 0)
          </if>
        </where>
        ORDER BY update_time DESC,id DESC
        </script>
        """)
    Page<AppSolutionEntity> summaries(Page<AppSolutionEntity> page, @Param("keyword") String keyword, @Param("application") String application);

    @Select("SELECT * FROM t_sys_app_solution WHERE id=#{id} FOR UPDATE")
    AppSolutionEntity lock(long id);
}
