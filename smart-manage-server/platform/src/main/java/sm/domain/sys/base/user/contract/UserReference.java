package sm.domain.sys.base.user.contract;

/** 用户领域的跨模块只读投影。业务输出按需选取已授权字段，不能直接透传引用。 */
public record UserReference(Long id, String number, String name, String username, String email,
        boolean enabled) {
}
