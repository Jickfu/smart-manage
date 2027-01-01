package sm.domain.sys.base.app.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.mapper.AppMapper.StatusApp;
import sm.domain.sys.base.app.mapper.AppMapper.StatusDomain;
import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.development.common.ApplicationUseCheck;
import sm.domain.sys.development.common.DesignApplications;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 基础设置、开发工作台与方案安装共同维护同一个应用身份，生命周期命令复用同一校验。 */
@Component
@RequiredArgsConstructor
class AppWriter {
    private static final Set<String> RESERVED_NUMBERS = Set.of("home", "apps", "builtin:inbox");
    private final AppMapper mapper;

    private final ApplicationUseCheck useCheck;
    private final CurrentUserContext user;

    long create(AppSaveForm form, String lineage) {
        if (form.getId() != null || form.getVersion() != null || form.getDomainId() == null || form.getNumber() == null
                || !form.getNumber().matches(DesignApplications.NUMBER_PATTERN)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择领域并填写有效的应用编码，最多 40 位小写字母、数字和下划线，以字母开头");
        }
        var domain = mapper.lockActiveDomain(form.getDomainId());
        if (domain == null || !domain.matches(DesignApplications.NUMBER_PATTERN)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择已启用且支持开发的领域");
        }
        long id = save(form, false);
        if (mapper.register(id, lineage) != 1) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "应用开发登记失败");
        }
        return id;
    }

    long save(AppSaveForm form, boolean enabledOnCreate) {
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
                if (mapper.anyManaged(List.of(entity.getId()))) {
                    throw new BizException(ResultEnum.DATA_CONFLICT, "开发应用创建后不能转属领域");
                }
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
            entity.setEnabled(enabledOnCreate);
            if (mapper.insert(entity) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
        } else {
            if (mapper.updateById(entity) == 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "应用已被其他用户修改，请刷新后重试");
            }
        }
        return entity.getId();
    }

    void deleteById(Long id) {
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
        if (mapper.hasCatalogUse(entity.getId(), entity.getNumber())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用已投用、正在编排菜单或已被方案使用，不能删除或更换所属领域");
        }
        if (mapper.hasWorkspaceGroup(entity.getId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用已有开发分组，请先移出资源并删除分组，再调整所属领域或删除应用");
        }
        if (mapper.hasPageDesign(entity.getNumber())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用已有单据、报表或首页设计，不能更换所属领域或删除应用");
        }
    }

    void change(long appId, Integer expectedVersion, boolean enabled) {
        var target = lock(List.of(appId)).getFirst();
        if (!target.managed()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择开发平台创建的应用");
        }
        if (expectedVersion != null && !expectedVersion.equals(target.app().version())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用已变化，请刷新后重试");
        }
        if (target.app().enabled() != enabled) {
            checkDirectory(List.of(target), enabled);
            useCheck.verify(target.application(), enabled);
            writeStatus(target, enabled);
        }
    }

    /** 同批次可能包含相互引用的应用，先在事务内切到最终状态，再按生效范围检查；失败回滚整批。 */
    void changeBatch(List<Long> ids, boolean enabled, boolean allowManaged) {
        var targets = lock(ids);
        if (!allowManaged && targets.stream().anyMatch(Target::managed)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "开发应用目录已变化，请刷新后重试");
        }
        var changed = targets.stream().filter(target -> target.app().enabled() != enabled).toList();
        checkDirectory(changed, enabled);
        changed.forEach(target -> writeStatus(target, enabled));
        // 停用领域内的普通应用不对外生效，恢复领域时统一核对。
        changed.stream().filter(target -> target.domain().enabled())
                .forEach(target -> useCheck.verify(target.application(), enabled));
    }

    private record Target(StatusDomain domain, StatusApp app) {
        boolean managed() {
            return app.developmentVersion() != null;
        }

        String application() {
            return domain.number() + "." + app.number();
        }
    }

    private List<Target> lock(List<Long> ids) {
        if (ids.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择应用");
        }
        // 固定按领域、应用及其主键排序加锁，锁后检查是否有普通应用已转到本批次以外的领域。
        var domains = mapper.lockStatusDomains(ids).stream().collect(Collectors.toMap(StatusDomain::id, domain -> domain));
        var apps = mapper.lockStatusApps(ids);
        if (apps.size() != ids.size()) {
            throw new BizException(ResultEnum.NOT_FOUND, "应用不存在");
        }
        if (apps.stream().anyMatch(app -> !domains.containsKey(app.domainId()))) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "所属领域已变化，请刷新后重试");
        }
        return apps.stream().map(app -> new Target(domains.get(app.domainId()), app)).toList();
    }

    private void checkDirectory(List<Target> targets, boolean enabled) {
        var managed = targets.stream().filter(Target::managed).toList();
        if (managed.stream().anyMatch(target -> !target.domain().enabled())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请先启用应用所属领域");
        }
        if (enabled && !managed.isEmpty() && mapper.countAppsWithLockedEntry(managed.stream().map(target -> target.app().id()).toList()) != managed.size()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请在菜单编排中启用至少一个页面及其所属分组后再上线");
        }
    }

    private void writeStatus(Target target, boolean enabled) {
        var app = target.app();
        if (mapper.changeStatus(app.id(), app.version(), enabled, user.getUserId()) != 1
                || enabled && target.managed() && mapper.markOnline(app.id(), app.developmentVersion()) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用状态已变化，请刷新后重试");
        }
    }
}
