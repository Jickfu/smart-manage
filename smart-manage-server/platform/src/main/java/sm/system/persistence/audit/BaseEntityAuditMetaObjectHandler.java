package sm.system.persistence.audit;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import sm.system.entity.BaseEntity;
import sm.system.security.context.CurrentOperatorProvider;

/**
 * 统一填充实体审计字段。
 *
 * @author Chekfu
 */
@Component
@RequiredArgsConstructor
public class BaseEntityAuditMetaObjectHandler implements MetaObjectHandler {

    private final CurrentOperatorProvider currentOperatorProvider;

    @Override
    public void insertFill(MetaObject metaObject) {
        // 仅对 BaseEntity 子类填充审计字段，避免误影响其他实体。
        if (!(metaObject.getOriginalObject() instanceof BaseEntity)) {
            return;
        }
        setFieldValByName("createTime", LocalDateTime.now(), metaObject);
        setFieldValByName("createUser", currentOperatorProvider.getCurrentUserIdOrNull(), metaObject);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        if (!(metaObject.getOriginalObject() instanceof BaseEntity entity)) {
            return;
        }
        // 工作流自动回写等场景没有登录人。setFieldValByName 忽略 null，会错误保留上一位修改人。
        entity.setUpdateTime(LocalDateTime.now());
        entity.setUpdateUser(currentOperatorProvider.getCurrentUserIdOrNull());
    }
}
