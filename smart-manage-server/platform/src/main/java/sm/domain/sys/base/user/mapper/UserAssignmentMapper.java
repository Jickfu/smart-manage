package sm.domain.sys.base.user.mapper;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.user.contract.AssignmentCounts;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;

@Mapper
public interface UserAssignmentMapper extends BaseMapper<UserAssignmentEntity> {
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

    /** 仅识别显式角色，默认角色不能把全部任职用户变成审批人。 */
    @Select("""
        <script>
        SELECT DISTINCT assignment.user_id
        FROM t_sys_user_assignment assignment
        JOIN t_sys_user person ON person.id = assignment.user_id AND person.enabled
        JOIN t_sys_org org ON org.id = assignment.org_id AND org.enabled AND NOT org.archived
        WHERE assignment.org_id = #{orgId} AND (false
        <if test="leaders">OR assignment.is_org_leader</if>
        <if test="users != null and !users.isEmpty()">
        OR assignment.user_id IN <foreach collection="users" item="uid" open="(" close=")" separator=",">#{uid}</foreach>
        </if>
        <if test="roles != null and !roles.isEmpty()">
        OR EXISTS(SELECT 1 FROM t_sys_user_role membership WHERE membership.user_id = assignment.user_id
        AND membership.org_id = assignment.org_id AND membership.role_id IN
        <foreach collection="roles" item="role" open="(" close=")" separator=",">#{role}</foreach>)
        </if>)
        ORDER BY assignment.user_id
        </script>
        """)
    List<Long> resolveMembers(@Param("orgId") Long orgId, @Param("users") Set<Long> users,
            @Param("roles") Set<Long> roles, @Param("leaders") boolean leaders);
}
