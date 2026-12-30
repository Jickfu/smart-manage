package sm.domain.workflow.process.flow.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.vo.BindingHistoryVO;

@Mapper
public interface BindingMapper extends BaseMapper<BindingEntity> {
    // 方案变更、授权变更和安装按业务互斥，提交之间只取共享锁。
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('workflow-business:' || #{business}, 0))")
    int lockBusiness(String business);

    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    @Select("SELECT 1 FROM pg_advisory_xact_lock_shared(hashtextextended('workflow-business:' || #{business}, 0))")
    int shareBusiness(String business);

    @Select("""
        <script>
        SELECT binding.id AS binding_id,binding.name,
        """ + ReleaseMapper.DEPENDENCIES + """
        FROM t_workflow_binding binding
        JOIN t_workflow_release release ON release.id=binding.release_id
        WHERE binding.enabled
        <trim prefix="AND (" suffix=")" prefixOverrides="OR">
          <if test="!keys.isEmpty()">
            OR binding.business_type IN
            <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
          </if>
          <if test="rules">OR release.model LIKE '%"serviceRevision"%'</if>
        </trim>
        ORDER BY binding.id
        </script>
        """)
    List<ReleaseMapper.Dependencies> activeDependencies(@Param("keys") Set<String> keys, @Param("rules") boolean rules);

    int appendHistory(@Param("id") Long id, @Param("bindingId") Long bindingId, @Param("revision") Integer revision,
            @Param("operation") String operation, @Param("actorId") Long actorId);

    Page<BindingHistoryVO> selectHistoryPage(Page<BindingHistoryVO> page, @Param("bindingId") Long bindingId,
            @Param("administrator") boolean administrator, @Param("orgId") Long orgId);
}
