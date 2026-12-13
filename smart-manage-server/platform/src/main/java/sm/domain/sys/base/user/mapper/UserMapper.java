package sm.domain.sys.base.user.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.model.UserCacheSnapshot;
import sm.domain.sys.base.user.model.UserCredentialSnapshot;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.vo.UserAssignedRoleVO;
import sm.system.query.ListSqlQuery;

/**
 * @author Chekfu
 */
@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {
    List<UserEntity> selectImportConflicts(@Param("numbers") Set<String> numbers,
            @Param("emails") Set<String> emails, @Param("phones") Set<String> phones);

    List<UserEntity> selectForUpdate(@Param("ids") List<Long> ids);

    boolean hasAvailableAssignment(@Param("userId") Long userId, @Param("orgId") Long orgId);

    int revokeCredentialsAfterAssignmentRemoval(@Param("id") Long id);

    UserEntity selectSecurityState(@Param("id") Long id);

    int updatePasswordByVerifiedEmail(@Param("snapshot") UserCredentialSnapshot snapshot, @Param("password") String password);

    int bindVerifiedEmail(@Param("snapshot") UserCredentialSnapshot snapshot, @Param("email") String email);

    int changeResetPassword(@Param("id") Long id, @Param("generation") Long generation, @Param("password") String password);

    Page<UserEntity> selectScopedPage(Page<UserEntity> page,
            @Param("keyword") String keyword,
            @Param("orgIds") List<Long> orgIds,
            @Param("unassigned") boolean unassigned,
            @Param("ids") List<Long> ids,
            @Param("listQuery") ListSqlQuery listQuery);

    List<UserAssignedRoleVO> selectAssignedRoles(@Param("userId") Long userId);

    List<UserReference> selectReferencesByIds(@Param("ids") List<Long> ids);

    UserCacheSnapshot selectCacheSnapshotById(@Param("id") Long id);
}
