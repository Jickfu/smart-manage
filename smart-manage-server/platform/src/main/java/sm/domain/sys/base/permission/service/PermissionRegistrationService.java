package sm.domain.sys.base.permission.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.permission.model.form.PermissionSaveForm;
import sm.system.security.authorization.AdministratorOnly;

/** 安装时仅注册自定义的应用级入口权限，不复制来源授权。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class PermissionRegistrationService {
    private final PermissionWriter writer;

    public long createGroupPermission(long appId, String number, String name) {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("分组权限注册须在应用目录事务内执行");
        }
        var form = new PermissionSaveForm();
        form.setAppId(appId);
        form.setName(name);
        form.setNumber(number);
        return writer.save(form);
    }
}
