package sm.domain.sys.development.appsolution.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.development.appsolution.model.entity.SolutionCandidateEntity;

@Mapper
public interface SolutionCandidateMapper extends BaseMapper<SolutionCandidateEntity> {
    // 列表不加载制品和包含目标人员标识的映射正文。
    @Select("""
        <script>
        SELECT id,version,number,name,release,application,lineage,digest,status,request_id,reviewer_id,review_time,update_time
        FROM t_sys_app_solution_candidate
        <where>
          <if test="application != null">application=#{application}</if>
          <if test="keyword != ''">
            AND (strpos(lower(name),lower(#{keyword})) > 0 OR strpos(number,lower(#{keyword})) > 0)
          </if>
        </where>
        ORDER BY update_time DESC,id DESC
        </script>
        """)
    Page<SolutionCandidateEntity> summaries(Page<SolutionCandidateEntity> page, @Param("keyword") String keyword, @Param("application") String application);

    @Select("SELECT * FROM t_sys_app_solution_candidate WHERE id=#{id} FOR UPDATE")
    SolutionCandidateEntity lock(long id);
}
