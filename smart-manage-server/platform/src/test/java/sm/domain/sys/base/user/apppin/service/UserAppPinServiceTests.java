package sm.domain.sys.base.user.apppin.service;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.app.model.vo.AppVO;
import sm.domain.sys.base.app.service.AppService;
import sm.domain.sys.base.user.apppin.controller.UserAppPinController;
import sm.domain.sys.base.user.apppin.mapper.UserAppPinMapper;
import sm.domain.sys.base.user.apppin.model.form.UserAppPinForm;
import sm.domain.sys.base.user.apppin.model.vo.PinnedAppVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.authorization.PersonalSessionAllowed;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserAppPinServiceTests {
    private final SessionCredentialGuard guard = mock(SessionCredentialGuard.class);

    @Test
    void inboxPinUsesCurrentUserWithoutRequiringBusinessApplicationAccess() throws Exception {
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        when(context.getOptionalOrgId()).thenReturn(null);
        AppService appService = mock(AppService.class);
        UserAppPinTxService txService = mock(UserAppPinTxService.class);
        var mapper = mock(UserAppPinMapper.class);
        var item = new PinnedAppVO();
        item.setNumber("builtin:inbox");
        when(mapper.selectUserPins(10L, null, false)).thenReturn(List.of(item));
        UserAppPinService service = new UserAppPinService(context, appService, mapper, txService, guard);
        for (String command : List.of("pin", "unpin")) {
            assertTrue(UserAppPinController.class.getMethod(command, UserAppPinForm.class).isAnnotationPresent(PersonalSessionAllowed.class));
        }
        service.pin("builtin:inbox");
        assertEquals(List.of(item), service.listCurrentUserPins());
        service.unpin("builtin:inbox");
        verify(txService).pinInbox(10L);
        verify(txService).unpinInbox(10L);
        verifyNoInteractions(appService, guard);
    }

    @Test
    void personalSessionCannotModifyBusinessAppPins() {
        var apps = mock(AppService.class);
        var txService = mock(UserAppPinTxService.class);
        var service = new UserAppPinService(mock(CurrentUserContext.class), apps, mock(UserAppPinMapper.class), txService, guard);
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR)).when(guard).requireOrganization();
        assertThrows(BizException.class, () -> service.pin("base"));
        assertThrows(BizException.class, () -> service.unpin("base"));
        verifyNoInteractions(apps, txService);
    }

    @Test
    void pinResolvesAccessibleApplicationBeforeWritingUserPreference() {
        CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
        AppService appService = mock(AppService.class);
        UserAppPinTxService txService = mock(UserAppPinTxService.class);
        when(currentUserContext.getUserId()).thenReturn(10L);
        AppVO app = new AppVO();
        app.setId(20L);
        when(appService.getUserAppByNumber(10L, "base")).thenReturn(app);
        UserAppPinService service = new UserAppPinService(currentUserContext, appService,
                mock(UserAppPinMapper.class), txService, guard);

        service.pin(" base ");

        verify(appService).getUserAppByNumber(10L, "base");
        verify(txService).pin(10L, 20L);
    }

    @Test
    void listUsesCurrentOrganizationButKeepsPreferenceUserScoped() {
        CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
        UserAppPinMapper mapper = mock(UserAppPinMapper.class);
        when(currentUserContext.getUserId()).thenReturn(10L);
        when(currentUserContext.getOptionalOrgId()).thenReturn(30L);
        when(currentUserContext.isAdministrator()).thenReturn(false);
        UserAppPinService service = new UserAppPinService(currentUserContext, mock(AppService.class),
                mapper, mock(UserAppPinTxService.class), guard);

        service.listCurrentUserPins();

        verify(mapper).selectUserPins(10L, 30L, false);
    }
}
