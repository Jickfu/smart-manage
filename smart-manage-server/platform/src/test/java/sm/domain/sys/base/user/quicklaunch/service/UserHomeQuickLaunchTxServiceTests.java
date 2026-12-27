package sm.domain.sys.base.user.quicklaunch.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.entity.UserHomeQuickLaunchEntity;
import sm.domain.sys.base.user.quicklaunch.model.enums.HomeScopeEnum;
import sm.domain.sys.base.user.quicklaunch.model.vo.QuickLaunchItemVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserHomeQuickLaunchTxServiceTests {
    private final UserHomeQuickLaunchMapper mapper = mock(UserHomeQuickLaunchMapper.class);
    private final UserHomeQuickLaunchTxService service = new UserHomeQuickLaunchTxService(mapper);

    @Test
    void replaceLocksUserAndWritesStableSequence() {
        when(mapper.lockUser(10L)).thenReturn(10L);
        when(mapper.selectAccessibleOptions(10L, 30L, false, 20L)).thenReturn(List.of(page(100L), page(101L)));
        when(mapper.insert(any(UserHomeQuickLaunchEntity.class))).thenReturn(1);
        ArgumentCaptor<UserHomeQuickLaunchEntity> entityCaptor = ArgumentCaptor.forClass(UserHomeQuickLaunchEntity.class);

        service.replace(10L, 30L, false, HomeScopeEnum.APPLICATION, 20L, List.of(101L, 100L));

        var order = inOrder(mapper);
        order.verify(mapper).lockUser(10L);
        order.verify(mapper).selectAccessibleOptions(10L, 30L, false, 20L);
        order.verify(mapper).deleteScope(10L, HomeScopeEnum.APPLICATION, 20L);
        verify(mapper, org.mockito.Mockito.times(2)).insert(entityCaptor.capture());
        assertEquals(List.of(101L, 100L), entityCaptor.getAllValues().stream()
                .map(UserHomeQuickLaunchEntity::getMenuId).toList());
        assertEquals(List.of(1, 2), entityCaptor.getAllValues().stream()
                .map(UserHomeQuickLaunchEntity::getSeq).toList());
    }

    @Test
    void revokedOrDuplicateMenuCannotReplaceSavedPreferences() {
        when(mapper.lockUser(10L)).thenReturn(10L);
        when(mapper.selectAccessibleOptions(10L, 30L, false, 20L)).thenReturn(List.of(page(100L)));
        var revoked = assertThrows(BizException.class, () -> service.replace(10L, 30L, false, HomeScopeEnum.APPLICATION, 20L, List.of(999L)));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), revoked.getCode());
        var duplicate = assertThrows(BizException.class, () -> service.replace(10L, 30L, false, HomeScopeEnum.APPLICATION, 20L, List.of(100L, 100L)));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), duplicate.getCode());
        verify(mapper, never()).deleteScope(any(), any(), any());
        verify(mapper, never()).insert(any(UserHomeQuickLaunchEntity.class));
    }

    @Test
    void replaceFailsWhenAnyPreferenceCannotBePersisted() {
        when(mapper.lockUser(10L)).thenReturn(10L);
        when(mapper.selectAccessibleOptions(10L, 30L, false, null)).thenReturn(List.of(page(100L)));
        when(mapper.insert(any(UserHomeQuickLaunchEntity.class))).thenReturn(0);

        var failure = assertThrows(BizException.class,
                () -> service.replace(10L, 30L, false, HomeScopeEnum.SYSTEM, null, List.of(100L)));
        assertEquals(ResultEnum.PERSISTENCE_ERROR.getCode(), failure.getCode());
    }

    private QuickLaunchItemVO page(Long id) {
        var page = new QuickLaunchItemVO();
        page.setMenuId(id);
        return page;
    }
}
