package sm.system.security;

/** 认证请求的持久化安全状态校验；实现必须绕过共享缓存，查询失败时拒绝请求。 */
public interface AuthenticatedSessionStateVerifier {
    void verify(Long userId, long credentialGeneration);

    /** 组织入口还需校验登录后可能失效的任职；个人入口保留切换组织能力。 */
    void verifyOrganization(Long userId, Long orgId);
}
