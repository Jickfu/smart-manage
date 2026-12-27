package sm.domain.sys.base.user.contract;

/** 仅判断本次签发的邮箱验证码能否继续投递，不向调用方暴露验证码、摘要或 Redis 键。 */
public interface EmailCodeStateReader {

    boolean isCurrent(String issuanceScope, String recipient, String issuanceId);
}
