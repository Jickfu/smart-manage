package sm.domain.workflow.process.flow.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.workflow.process.flow.model.entity.InstanceEntity;

@Mapper
public interface InstanceMapper extends BaseMapper<InstanceEntity> {
    /** 与单轮参与规则一致。只判断是否有权读取，避免逐轮加载实例快照和办理记录。 */
    @Select("""
        <script>
        SELECT EXISTS (
            SELECT 1 FROM t_workflow_instance inst
            WHERE inst.business_type = #{businessType} AND inst.business_id = #{businessId}
              AND inst.id IN <foreach collection="instanceIds" item="instanceId" open="(" close=")" separator=",">#{instanceId}</foreach>
              AND inst.org_id IN <foreach collection="orgIds" item="orgId" open="(" close=")" separator=",">#{orgId}</foreach>
              AND (inst.applicant_id = #{actor} OR inst.submitter_id = #{actor} OR EXISTS (
                  SELECT 1 FROM t_workflow_task task WHERE task.instance_id = inst.id
                    AND task.assignee_id = #{actor} AND task.status != 'CANCELLED'
              ))
        )
        </script>
        """)
    boolean participatesInAny(@Param("businessType") String businessType, @Param("businessId") Long businessId,
            @Param("instanceIds") List<Long> instanceIds, @Param("orgIds") List<Long> orgIds, @Param("actor") Long actor);
}
