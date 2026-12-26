package sm.domain.sys.base.role.mapper;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.common.model.vo.ReferenceVO;
import sm.domain.sys.base.role.model.form.RoleMemberForm;
import sm.domain.sys.base.role.model.vo.PermissionUsageVO;
import sm.domain.sys.base.role.model.vo.RoleMembersVO;
import sm.domain.sys.base.role.model.vo.UserEffectivePermissionVO;

/** 授权关系的只读投影，不包含联系方式、凭据或用户详情。 */
@Mapper
public interface AuthorizationQueryMapper {
    UserEffectivePermissionVO selectUser(@Param("userId") Long userId);

    List<UserEffectivePermissionVO.Assignment> selectAssignments(@Param("userId") Long userId);

    List<UserEffectivePermissionVO.RoleSource> selectRoles(@Param("userId") Long userId, @Param("orgId") Long orgId);

    List<UserEffectivePermissionVO.Permission> selectPermissions(@Param("userId") Long userId, @Param("orgId") Long orgId);

    List<UserEffectivePermissionVO.Scope> selectScopes(@Param("userId") Long userId, @Param("orgId") Long orgId);

    RoleMembersVO selectMemberSummary(@Param("roleId") Long roleId);

    Page<RoleMembersVO.Member> selectMembers(Page<RoleMembersVO.Member> page, @Param("form") RoleMemberForm form, @Param("includeInherited") boolean includeInherited);

    PermissionUsageVO selectPermission(@Param("id") Long id);

    List<ReferenceVO> selectRoleReferences(@Param("id") Long id);

    List<PermissionUsageVO.Menu> selectMenuReferences(@Param("id") Long id);
}
