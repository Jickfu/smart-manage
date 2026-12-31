package sm.domain.sys.base.permission.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.permission.model.form.PermissionSaveForm;

/** 权限定义页的独立事务入口。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class PermissionTxService {
    private final PermissionWriter writer;
    private final AppReferenceService applications;

    public Long save(PermissionSaveForm form) {
        // 转为应用级权限时也要先锁目标应用，再锁待转属的权限行。安装器注册分组权限时已持有应用锁。
        if (form.getAppId() != null && form.getFeatureId() == null) {
            applications.requireForKeyShare(form.getAppId());
        }
        return writer.save(form);
    }

    public void deleteById(Long id) {
        writer.deleteById(id);
    }
}
