package sm.domain.sys.base.user.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.common.constant.UserConstant;
import sm.domain.sys.base.user.contract.EmailCodeStateReader;
import sm.domain.sys.base.user.mapper.UserMapper;

/** 重新检查验证码的业务有效性，避免向旧邮箱或旧凭据代际继续投递。 */
@Service
@RequiredArgsConstructor
public class UserEmailCodeStateService implements EmailCodeStateReader {
    private final UserMapper userMapper;
    private final StringRedisTemplate redisTemplate;

    @Override
    public boolean isCurrent(String issuanceScope, String recipient, String issuanceId) {
        String namespace;
        if ("registration".equals(issuanceScope)) {
            namespace = "registration:" + UserEmailPasswordService.digest(recipient);
        } else {
            String[] parts = issuanceScope.split(":", 2);
            if (parts.length != 2) {
                return false;
            }
            var user = userMapper.selectById(Long.valueOf(parts[1]));
            if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
                return false;
            }
            String purpose = parts[0];
            if ("bind".equals(purpose)) {
                purpose += ":" + UserEmailPasswordService.digest(recipient);
            } else if (!("recovery".equals(purpose) || "current".equals(purpose))
                    || UserConstant.SUPER_ADMIN.equals(user.getUsername()) || user.getEmailVerifiedAt() == null
                    || !recipient.equalsIgnoreCase(user.getEmail())) {
                return false;
            }
            // 代际、原邮箱或绑定目标发生变化后，重建的命名空间无法命中旧签发批次。
            namespace = UserEmailPasswordService.namespace(purpose, UserEmailPasswordService.snapshot(user));
        }
        String codeKey = UserEmailPasswordService.codeKeys(namespace).getFirst();
        return issuanceId.equals(redisTemplate.opsForHash().get(codeKey, "issuance"));
    }
}
