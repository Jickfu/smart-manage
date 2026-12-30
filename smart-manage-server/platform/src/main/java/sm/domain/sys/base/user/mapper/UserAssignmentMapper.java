package sm.domain.sys.base.user.mapper;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.base.user.contract.AssignmentCounts;
import sm.domain.sys.base.user.contract.OrganizationMemberReader.Seat;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;

@Mapper
public interface UserAssignmentMapper extends BaseMapper<UserAssignmentEntity> {
    // 组织子树、角色成员都允许新增，仅锁住已有行不能稳定参与人集合。遇到并发维护立即退出，避免相互等待。
    @Update("CALL public.sm_lock_workflow_review()")
    void lockForWorkflowReview();

    @Select("""
            <script>
            SELECT EXISTS (
                SELECT 1 FROM t_sys_user_assignment a
                JOIN t_sys_user b ON b.id = a.user_id AND b.enabled
                WHERE a.is_primary AND a.org_id IN
                <foreach collection="orgIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            )
            </script>
            """)
    boolean hasEnabledPrimaryAssignments(@Param("orgIds") Collection<Long> orgIds);

    @Select("""
            <script>
            SELECT count(*) FILTER (WHERE a.is_primary)::integer AS primary_user_count,
                   count(*) FILTER (WHERE a.is_primary AND b.enabled)::integer AS enabled_primary_user_count,
                   count(DISTINCT a.user_id) FILTER (WHERE NOT a.is_primary)::integer AS secondary_user_count
            FROM t_sys_user_assignment a JOIN t_sys_user b ON b.id = a.user_id
            WHERE a.org_id IN
            <foreach collection="orgIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    AssignmentCounts countAssignments(@Param("orgIds") Collection<Long> orgIds);

    @Select("""
        SELECT DISTINCT assignment.org_id
        FROM t_sys_user_assignment assignment
        JOIN t_sys_user person ON person.id = assignment.user_id AND person.enabled
        JOIN t_sys_org org ON org.id = assignment.org_id AND org.enabled AND NOT org.archived
        WHERE assignment.user_id = #{userId}
        ORDER BY assignment.org_id
        """)
    List<Long> availableOrgIds(@Param("userId") Long userId);

    /** 运行期和环境审核共用有效任职与显式角色语义。未查询角色时不扫描授权表。 */
    @Select("""
        <script>
        SELECT assignment.org_id, assignment.user_id,
          <choose><when test="roles != null and !roles.isEmpty()">membership.role_id</when><otherwise>NULL::bigint</otherwise></choose> AS role_id,
          assignment.is_org_leader AS leader, assignment.id AS assignment_id,
          <choose><when test="roles != null and !roles.isEmpty()">membership.id</when><otherwise>NULL::bigint</otherwise></choose> AS membership_id
        FROM t_sys_user_assignment assignment
        JOIN t_sys_user person ON person.id = assignment.user_id AND person.enabled
        JOIN t_sys_org org ON org.id = assignment.org_id AND org.enabled AND NOT org.archived
        <if test="roles != null and !roles.isEmpty()">
        LEFT JOIN t_sys_user_role membership ON membership.user_id = assignment.user_id
            AND membership.org_id = assignment.org_id AND membership.role_id IN
            <foreach collection="roles" item="role" open="(" close=")" separator=",">#{role}</foreach>
        </if>
        WHERE assignment.org_id IN
        <foreach collection="orgIds" item="id" open="(" close=")" separator=",">#{id}</foreach>
        AND (false
        <if test="leaders">OR assignment.is_org_leader</if>
        <if test="users != null and !users.isEmpty()">
        OR assignment.user_id IN <foreach collection="users" item="uid" open="(" close=")" separator=",">#{uid}</foreach>
        </if>
        <if test="roles != null and !roles.isEmpty()">OR membership.role_id IS NOT NULL</if>)
        ORDER BY assignment.org_id, assignment.user_id, role_id, assignment.id, membership_id
        </script>
        """)
    List<Seat> resolveSeats(@Param("orgIds") Set<Long> orgIds, @Param("users") Set<Long> users,
            @Param("roles") Set<Long> roles, @Param("leaders") boolean leaders);
}
