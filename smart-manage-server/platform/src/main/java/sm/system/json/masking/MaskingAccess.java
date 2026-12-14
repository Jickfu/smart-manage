package sm.system.json.masking;

import cn.dev33.satoken.stp.StpUtil;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.annotation.JsonSerialize;

/** 同一份 JSON 中，明文标记与受同一权限控制的字段必须使用同一次判定。 */
@JsonSerialize(using = MaskingAccess.Serializer.class)
public record MaskingAccess(String revealPermission) {

    boolean canReveal(SerializationContext context) {
        if (revealPermission == null || revealPermission.isBlank()) {
            return false;
        }
        // Jackson 属性只在本次序列化中有效，不跨请求复用授权结果。
        if (context.getAttribute(this) instanceof Boolean decision) {
            return decision;
        }
        boolean allowed;
        try {
            allowed = StpUtil.isLogin() && StpUtil.hasPermission(revealPermission);
        } catch (RuntimeException exception) {
            // 安全上下文不可用时一律脱敏。
            allowed = false;
        }
        context.setAttribute(this, allowed);
        return allowed;
    }

    public static final class Serializer extends ValueSerializer<MaskingAccess> {
        @Override
        public void serialize(MaskingAccess value, JsonGenerator generator, SerializationContext context) throws JacksonException {
            generator.writeBoolean(value.canReveal(context));
        }
    }
}
