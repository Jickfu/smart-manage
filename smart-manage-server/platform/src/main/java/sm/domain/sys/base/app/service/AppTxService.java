package sm.domain.sys.base.app.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.model.form.AppSaveForm;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class AppTxService {
    private final AppMapper mapper;
    private final AppWriter writer;
    private final AppDevelopmentService development;

    public Long save(AppSaveForm form) {
        return writer.save(form, true);
    }

    public void deleteById(Long id) {
        writer.deleteById(id);
    }

    public void updateEnabled(List<Long> ids, boolean enabled) {
        // 从基础设置批量启停也要经过开发应用的管理员身份校验和占用检查，整批失败回滚。
        var targets = ids.stream().distinct().toList();
        if (!targets.isEmpty() && mapper.anyManaged(targets)) {
            development.updateEnabled(targets, enabled);
        } else {
            writer.changeBatch(targets, enabled, false);
        }
    }
}
