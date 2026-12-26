package sm.domain.workflow.process.flow.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import sm.domain.workflow.process.flow.model.entity.InstanceEntity;

@Mapper
public interface InstanceMapper extends BaseMapper<InstanceEntity> {
    /** 脚本进程最多运行 15 秒，额外预留启动和提交时间。实例版本区分同一节点的不同领取者。 */
    @Update("""
        UPDATE t_workflow_instance
        SET script_claim_until = clock_timestamp() + interval '30 seconds', version = version + 1
        WHERE id = #{id} AND version = #{version} AND status = 'RUNNING' AND pending = 'ENTER'
          AND (script_claim_until IS NULL OR script_claim_until <= clock_timestamp())
        """)
    int claimScript(@Param("id") Long id, @Param("version") Integer version);

    /** 锁定实例后以数据库当前时刻校验，不能用事务开始时间判断等待行锁期间是否过期。 */
    @Select("""
        SELECT EXISTS (
            SELECT 1 FROM t_workflow_instance
            WHERE id = #{id} AND version = #{version} AND script_claim_until > clock_timestamp()
        )
        """)
    boolean hasActiveScriptClaim(@Param("id") Long id, @Param("version") Integer version);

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
