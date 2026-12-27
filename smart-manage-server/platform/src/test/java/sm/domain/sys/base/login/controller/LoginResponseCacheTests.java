package sm.domain.sys.base.login.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import sm.domain.sys.base.login.service.LoginService;
import sm.domain.sys.base.login.service.TemporaryLoginService;
import sm.domain.sys.base.user.controller.UserController;
import sm.domain.sys.base.user.service.UserProfileService;
import sm.system.security.crypto.BrowserPasswordCipher;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class LoginResponseCacheTests {
    @Mock
    private LoginService login;
    @Mock
    private TemporaryLoginService temporaryLogin;
    @Mock
    private UserProfileService profile;
    @Mock
    private BrowserPasswordCipher cipher;
    @InjectMocks
    private LoginController loginController;
    @InjectMocks
    private UserController userController;

    @Test
    void sessionOrganizationChoicesAndAuthenticationStateAreNeverCached() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(loginController, userController).build();
        for (String path : new String[]{"/sys/base/session", "/sys/base/user/current/organizations",
                "/sys/base/user/current/password/publicKey", "/sys/base/user/temporaryLogin/publicKey",
                "/sys/base/user/temporaryLogin/safe"}) {
            mvc.perform(get(path)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
    }
}
