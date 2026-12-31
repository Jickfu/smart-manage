package sm.domain.sys.base.app.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.system.security.authorization.AdministratorOnly;

/** 开发工作台与安装器在各自事务内调用的目录写入能力。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class AppDevelopmentService {
    private final AppWriter writer;

    public long create(AppSaveForm form, String lineage) {
        requireTransaction();
        return writer.create(form, lineage);
    }

    public void update(AppSaveForm form) {
        requireTransaction();
        if (form.getId() == null) {
            throw new IllegalArgumentException("更新应用配置必须指定应用ID");
        }
        writer.save(form, false);
    }

    public void activate(long appId) {
        requireTransaction();
        writer.change(appId, null, true);
    }

    public void updateEnabled(List<Long> ids, boolean enabled) {
        requireTransaction();
        writer.changeBatch(ids, enabled, true);
    }

    public void changeStatus(long appId, int version, boolean enabled) {
        requireTransaction();
        writer.change(appId, version, enabled);
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("应用目录变更须在调用方的可写事务中执行");
        }
    }
}
