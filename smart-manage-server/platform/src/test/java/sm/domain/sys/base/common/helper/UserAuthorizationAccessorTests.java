package sm.domain.sys.base.common.helper;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.role.mapper.RoleMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserAuthorizationAccessorTests {
    @Test
    void eachDecisionReadsCurrentDatabaseGrantsWithoutCacheFallback() {
        var permissions = mock(PermissionMapper.class);
        var roles = mock(RoleMapper.class);
        when(permissions.selectUserPermissionNumbers(1L, 2L, null))
                .thenReturn(List.of("before"), List.of());
        when(roles.selectUserRoleNumbers(1L, 2L)).thenReturn(List.of("role"));
        var accessor = new UserAuthorizationAccessor(permissions, roles);
        assertEquals(List.of("before"), accessor.permissionNumbers(1L, 2L));
        assertEquals(List.of(), accessor.permissionNumbers(1L, 2L));
        verifyNoInteractions(roles);
        assertEquals(List.of("role"), accessor.roleNumbers(1L, 2L));
        verify(permissions, times(2)).selectUserPermissionNumbers(1L, 2L, null);
        when(permissions.selectUserPermissionNumbers(1L, 2L, null)).thenThrow(new IllegalStateException());
        assertThrows(IllegalStateException.class, () -> accessor.permissionNumbers(1L, 2L));
    }
}
