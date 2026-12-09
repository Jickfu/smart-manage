package sm.domain.sys.base.login.constant;

/** 登录审计元数据键。 */
public final class LoginAuditConstant {
    /** 本次登录使用的用户名或邮箱，不参与会话身份与权限判断。 */
    public static final String LOGIN_IDENTIFIER = "loginIdentifier";

    private LoginAuditConstant() {
    }
}
