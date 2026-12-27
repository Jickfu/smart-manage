package sm.domain.sys.base.user.quicklaunch.service;

import java.util.List;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.app.model.vo.AppVO;
import sm.domain.sys.base.app.service.AppService;
import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.enums.HomeScopeEnum;
import sm.domain.sys.base.user.quicklaunch.model.form.QuickLaunchSaveForm;
import sm.domain.sys.base.user.quicklaunch.model.form.QuickLaunchScopeForm;
import sm.domain.sys.base.user.quicklaunch.model.vo.QuickLaunchItemVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserHomeQuickLaunchServiceTests {
    private final CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
    private final AppService appService = mock(AppService.class);
    private final UserHomeQuickLaunchMapper mapper = mock(UserHomeQuickLaunchMapper.class);
    private final UserHomeQuickLaunchTxService txService = mock(UserHomeQuickLaunchTxService.class);
    private final UserHomeQuickLaunchService service = new UserHomeQuickLaunchService(
            currentUserContext, appService, mapper, txService);

    @Test
    void applicationListResolvesCurrentUsersAccessibleApplication() {
        when(currentUserContext.getUserId()).thenReturn(10L);
        when(currentUserContext.getOptionalOrgId()).thenReturn(30L);
        when(currentUserContext.getOrgId()).thenReturn(30L);
        AppVO application = application(20L, "base", "系统管理");
        when(appService.getUserAppByNumber(10L, "base")).thenReturn(application);
        QuickLaunchScopeForm form = applicationScope(" base ");

        service.list(form);

        verify(mapper).selectCurrentUserItems(10L, 30L, false, HomeScopeEnum.APPLICATION, 20L);
    }

    @Test
    void inaccessibleApplicationClearsOnlyTheDisplayedShortcuts() {
        when(currentUserContext.getUserId()).thenReturn(10L);
        when(currentUserContext.getOptionalOrgId()).thenReturn(30L);
        when(appService.getUserAppByNumber(10L, "base")).thenThrow(new BizException(ResultEnum.NOT_FOUND));
        QuickLaunchSaveForm form = new QuickLaunchSaveForm();
        form.setScope(HomeScopeEnum.APPLICATION);
        form.setAppNumber("base");
        form.setMenuIds(List.of(101L));

        assertEquals(List.of(), service.list(form));
        assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> service.configuration(form)).getCode());
        assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
        verifyNoInteractions(mapper, txService);
    }

    @Test
    void listPropagatesAuthenticationErrors() {
        when(currentUserContext.getUserId()).thenReturn(10L);
        when(currentUserContext.getOptionalOrgId()).thenReturn(30L);
        when(appService.getUserAppByNumber(10L, "base")).thenThrow(new BizException(ResultEnum.UNAUTHORIZED));

        var failure = assertThrows(BizException.class, () -> service.list(applicationScope("base")));
        assertEquals(ResultEnum.UNAUTHORIZED.getCode(), failure.getCode());
        verifyNoInteractions(mapper, txService);
    }

    @Test
    void systemConfigurationLoadsOptionsOnceAndSaveDelegatesAuthorizationToTheTransaction() {
        when(currentUserContext.getUserId()).thenReturn(10L);
        when(currentUserContext.getOptionalOrgId()).thenReturn(30L);
        when(currentUserContext.getOrgId()).thenReturn(30L);
        List<QuickLaunchItemVO> pages = LongStream.rangeClosed(1L, 50L).mapToObj(this::page).toList();
        when(mapper.selectAccessibleOptions(10L, 30L, false, null)).thenReturn(pages);
        when(mapper.selectMenuIds(10L, HomeScopeEnum.SYSTEM, null)).thenReturn(List.of(2L, 100L, 1L));
        QuickLaunchSaveForm form = new QuickLaunchSaveForm();
        form.setScope(HomeScopeEnum.SYSTEM);
        form.setMenuIds(List.of(50L, 1L));

        var configuration = service.configuration(form);
        assertEquals(pages, configuration.getOptions());
        assertEquals(List.of(2L, 1L), configuration.getSelectedMenuIds());
        verify(mapper).selectAccessibleOptions(10L, 30L, false, null);

        service.save(form);
        verify(mapper).selectAccessibleOptions(10L, 30L, false, null);
        verify(txService).replace(10L, 30L, false, HomeScopeEnum.SYSTEM, null, List.of(50L, 1L));
        verifyNoInteractions(appService);
    }

    @Test
    void systemScopeRejectsApplicationNumber() {
        QuickLaunchScopeForm form = new QuickLaunchScopeForm();
        form.setScope(HomeScopeEnum.SYSTEM);
        form.setAppNumber("base");

        assertThrows(BizException.class, () -> service.list(form));
    }

    @Test
    void savePreservesSelectedMenuOrder() {
        when(currentUserContext.getUserId()).thenReturn(10L);
        AppVO application = application(20L, "base", "系统管理");
        when(appService.getUserAppByNumber(10L, "base")).thenReturn(application);
        when(currentUserContext.getOrgId()).thenReturn(30L);
        QuickLaunchSaveForm form = new QuickLaunchSaveForm();
        form.setScope(HomeScopeEnum.APPLICATION);
        form.setAppNumber("base");
        form.setMenuIds(List.of(101L, 100L));

        service.save(form);

        verify(txService).replace(10L, 30L, false, HomeScopeEnum.APPLICATION, 20L, List.of(101L, 100L));
        verifyNoInteractions(mapper);
    }

    private QuickLaunchScopeForm applicationScope(String appNumber) {
        QuickLaunchScopeForm form = new QuickLaunchScopeForm();
        form.setScope(HomeScopeEnum.APPLICATION);
        form.setAppNumber(appNumber);
        return form;
    }

    private AppVO application(Long id, String number, String name) {
        AppVO application = new AppVO();
        application.setId(id);
        application.setNumber(number);
        application.setName(name);
        return application;
    }

    private QuickLaunchItemVO page(Long id) {
        QuickLaunchItemVO page = new QuickLaunchItemVO();
        page.setMenuId(id);
        page.setAppNumber("app-" + id);
        return page;
    }
}
