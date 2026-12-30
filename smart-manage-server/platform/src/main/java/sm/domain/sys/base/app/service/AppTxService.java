package sm.domain.sys.base.app.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.util.EnabledCommandUtil;

/**
 * 应用事务服务 —— 所有写操作在类级别事务中执行
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class AppTxService {
    private static final Set<String> RESERVED_NUMBERS = Set.of("home", "apps", "builtin:inbox");
    private final AppMapper mapper;

    public Long save(AppSaveForm form) {
        AppEntity entity;
        if (form.getId() != null) {
            entity = mapper.selectForUpdate(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "应用不存在");
            }
            if (form.getVersion() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "修改应用时乐观锁版本号不能为空");
            }
            if (!Objects.equals(entity.getVersion(), form.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "应用已被其他用户修改，请刷新后重试");
            }
            // 启动链接和常驻任务按编码定位应用，修改编码会使原有引用失效。
            if (!Objects.equals(entity.getNumber(), form.getNumber())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "应用编码创建后不能修改");
            }
            if (!Objects.equals(entity.getDomainId(), form.getDomainId())) {
                requireNoDevelopmentResources(entity);
            }
        } else {
            // 工作台直接按这些键激活系统页签，重名的业务应用无法从入口打开。
            String number = form.getNumber().strip();
            if (RESERVED_NUMBERS.contains(number)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "应用编码不能使用工作台保留值");
            }
            entity = new AppEntity();
            entity.setNumber(number);
        }
        entity.setName(form.getName());
        entity.setIcon(form.getIcon() == null || form.getIcon().isBlank() ? AppDefaults.ICON : form.getIcon());
        entity.setIconColor(form.getIconColor() == null || form.getIconColor().isBlank() ? AppDefaults.ICON_COLOR : form.getIconColor());
        entity.setSeq(form.getSeq() != null ? form.getSeq() : 99);
        entity.setDescription(form.getDescription());
        entity.setDomainId(form.getDomainId());
        if (form.getId() == null) {
            entity.setEnabled(true);
            if (mapper.insert(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
        } else {
            if (mapper.updateById(entity) == 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "应用已被其他用户修改，请刷新后重试");
            }
        }
        return entity.getId();
    }

    public void deleteById(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "应用ID不能为空");
        }
        AppEntity entity = mapper.selectForUpdate(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "应用不存在");
        }
        requireNoDevelopmentResources(entity);
        if (mapper.deleteById(id) == 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用已被其他用户删除");
        }
    }

    private void requireNoDevelopmentResources(AppEntity entity) {
        // 新建设计和分组先取应用共享锁。取得排他锁后另发查询，读取等待期间已经提交的资源。
        if (mapper.hasWorkspaceGroup(entity.getId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用已有开发分组，请先移出资源并删除分组，再调整所属领域或删除应用");
        }
        if (mapper.hasBillDesign(entity.getNumber())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用已有单据设计，不能更换所属领域或删除应用");
        }
    }

    public void updateEnabled(List<Long> ids, boolean enabled) {
        EnabledCommandUtil.update(mapper, AppEntity::getId, AppEntity::getEnabled, ids, enabled, "应用");
    }
}
