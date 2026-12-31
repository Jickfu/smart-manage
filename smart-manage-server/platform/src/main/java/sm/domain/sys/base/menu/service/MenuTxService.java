package sm.domain.sys.base.menu.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class MenuTxService {
    private final MenuWriter writer;
    private final AppReferenceService applications;

    public Long save(MenuSaveForm form) {
        // 编排与安装已持有应用排他锁，只有基础设置的独立保存需要先锁目标应用。
        applications.requireForKeyShare(form.getAppId());
        return writer.save(form);
    }

    public void deleteById(MenuCommandForm form) {
        writer.deleteById(form);
    }

    public void updateEnabled(List<MenuCommandForm> items, boolean enabled) {
        writer.updateEnabled(items, enabled);
    }
}
