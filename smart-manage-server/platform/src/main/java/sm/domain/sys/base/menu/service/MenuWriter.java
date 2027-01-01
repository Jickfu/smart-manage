package sm.domain.sys.base.menu.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.feature.model.entity.FeatureEntity;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.menu.contract.MenuOwnership;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.menu.service.MenuArrangementService.LockedCatalog;
import sm.domain.sys.base.permission.model.entity.PermissionEntity;
import sm.domain.sys.base.permission.service.PermissionReferenceService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 基础设置、工作台编排与方案安装共用入口校验和更新逻辑。 */
@Component
@RequiredArgsConstructor
class MenuWriter {
    static final String LAST_PUBLISHED_ENTRY = "已发布页面须保留至少一个匹配入口，请停用该菜单或先添加其他入口";
    private static final Pattern MENU_NUMBER_PATTERN = Pattern.compile("^[a-z][a-z0-9]*(?:_[a-z0-9]+)*$");

    private final CurrentUserContext currentUserContext;
    private final MenuMapper mapper;
    private final PermissionReferenceService permissionReferenceService;
    private final FeatureReferenceService featureReferenceService;
    private final MenuPageCatalog pageCatalog;
    private final MenuOwnership ownership;

    Long save(MenuSaveForm form) {
        return save(form, null, null);
    }

    Long save(MenuSaveForm form, Boolean enabled, LockedCatalog catalog) {
        if (form.getParentId() != null && form.getParentId() < 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "父分组ID无效");
        }
        Map<Long, MenuEntity> locked = catalog == null ? lockMenuAndParent(form) : catalog.menus();
        MenuEntity entity = new MenuEntity();
        if (form.getId() != null) {
            if (form.getVersion() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "编辑菜单时版本不能为空");
            }
            entity = locked.get(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "菜单不存在");
            }
            if (!form.getVersion().equals(entity.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "菜单已被其他用户修改");
            }
            if (entity.getLevel() == MenuLevelEnum.CATEGORY
                    && (form.getLevel() != MenuLevelEnum.CATEGORY || !Objects.equals(entity.getAppId(), form.getAppId()))) {
                requireNoChildren(entity.getId(), "分组下存在子菜单，请先移出子菜单再修改类型或所属应用");
            }
        }
        if (form.getNumber() == null || !MENU_NUMBER_PATTERN.matcher(form.getNumber()).matches()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "菜单编码必须为小写字母、数字和下划线，且以小写字母开头");
        }
        // 菜单编码会用于可分享的应用入口，创建后必须保持稳定。
        if (form.getId() != null && !Objects.equals(entity.getNumber(), form.getNumber())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "菜单编码创建后不能修改");
        }
        // 编排已在应用锁内核对全量编码、ID 和批内重复项。
        if (catalog == null && mapper.selectCount(new LambdaQueryWrapper<MenuEntity>()
                .eq(MenuEntity::getAppId, form.getAppId())
                .eq(MenuEntity::getNumber, form.getNumber())
                .ne(form.getId() != null, MenuEntity::getId, form.getId())) > 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "同一应用下菜单编码不能重复");
        }
        if (form.getId() != null) {
            boolean replacing = !Objects.equals(entity.getFeatureId(), form.getFeatureId())
                    || entity.getTargetType() != form.getTargetType() || entity.getLevel() != form.getLevel()
                    || !Objects.equals(entity.getComponent(), form.getComponent()) || !Objects.equals(entity.getAppId(), form.getAppId());
            if (replacing || !Objects.equals(entity.getPermissionId(), form.getPermissionId())
                    || entity.getLevel() == MenuLevelEnum.PAGE && !Objects.equals(entity.getPath(), form.getPath())) {
                requireLocalBinding(entity, catalog);
            }
            if (replacing && catalog == null) {
                requireOtherPublishedEntry(entity);
            }
        }
        entity.setNumber(form.getNumber());
        entity.setName(form.getName());
        if (form.getLevel() == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "菜单层级不能为空");
        }
        // 菜单层级收敛为两级：分组/页面
        if (!(form.getLevel().equals(MenuLevelEnum.CATEGORY) || form.getLevel().equals(MenuLevelEnum.PAGE))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "菜单层级只能是分组或页面");
        }
        // 页面可以位于应用根级，也可以归入同应用分组；页面始终必须关联功能和权限。
        if (form.getLevel().equals(MenuLevelEnum.PAGE)) {
            if (form.getParentId() != null && form.getParentId() > 0) {
                if (Objects.equals(form.getId(), form.getParentId())) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "页面菜单不能选择自身作为父分组");
                }
                MenuEntity parent = locked.get(form.getParentId());
                if (parent == null || !MenuLevelEnum.CATEGORY.equals(parent.getLevel())
                        || !Objects.equals(parent.getAppId(), form.getAppId())) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "页面菜单父级必须是同一应用下的分组");
                }
            }
            if (form.getFeatureId() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "页面层级菜单必须选择所属功能");
            }
            if (form.getPermissionId() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "页面层级菜单必须选择权限");
            }
            if (form.getTargetType() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "页面层级菜单必须选择目标类型");
            }
            entity.setTargetType(form.getTargetType());
            if (MenuTargetTypeEnum.INTERNAL_PAGE.equals(form.getTargetType())) {
                if (form.getPath() == null || form.getPath().isBlank()) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "内部页面菜单必须填写路径");
                }
                if (form.getComponent() == null || form.getComponent().isBlank()) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "内部页面菜单必须填写组件");
                }
                entity.setPath(form.getPath().trim());
                entity.setComponent(form.getComponent().trim());
                entity.setExternalUrl(null);
                entity.setExternalOpenMode(null);
            } else if (MenuTargetTypeEnum.EXTERNAL_LINK.equals(form.getTargetType())) {
                String externalUrl = validateExternalUrl(form.getExternalUrl());
                if (form.getExternalOpenMode() == null) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "外部链接菜单必须选择打开方式");
                }
                entity.setPath(null);
                entity.setComponent(null);
                entity.setExternalUrl(externalUrl);
                entity.setExternalOpenMode(form.getExternalOpenMode());
            } else {
                throw new BizException(ResultEnum.PARAM_ERROR, "页面目标类型无效");
            }
        } else {
            if (form.getParentId() != null && form.getParentId() > 0) {
                throw new BizException(ResultEnum.PARAM_ERROR, "分组菜单必须位于应用根级");
            }
            if (form.getFeatureId() != null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "分组菜单不能选择所属功能");
            }
            if (form.getPermissionId() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "分组菜单必须选择应用级入口权限");
            }
            entity.setPath(null);
            entity.setComponent(null);
            entity.setTargetType(null);
            entity.setExternalUrl(null);
            entity.setExternalOpenMode(null);
        }
        entity.setPermissionId(form.getPermissionId());
        FeatureEntity feature = form.getFeatureId() == null ? null : featureReferenceService.requireForShare(form.getFeatureId());
        if (feature != null && !Objects.equals(feature.getAppId(), form.getAppId())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "菜单与功能必须属于同一应用");
        }
        // 功能隐藏仅禁止新增引用。编辑窗口打开后功能可能被隐藏，保留原引用仍可维护已有入口。
        if (feature != null && !Boolean.TRUE.equals(feature.getVisible()) && !Objects.equals(entity.getFeatureId(), feature.getId())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "所选功能已隐藏，请重新选择所属功能");
        }
        if (feature != null && entity.getTargetType() == MenuTargetTypeEnum.INTERNAL_PAGE) {
            boolean published = feature.getFeatureKey().equals(entity.getComponent())
                    && (catalog == null ? mapper.publishedPages(form.getAppId()).stream().anyMatch(page -> page.featureId().equals(feature.getId())) : catalog.published().contains(feature.getId()));
            if (published) {
                if (!("/" + entity.getComponent()).equals(entity.getPath())) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "菜单路径与页面发布定义不一致");
                }
            } else {
                pageCatalog.requireEntry(entity.getComponent(), feature.getFeatureKey());
            }
        }
        entity.setFeatureId(feature == null ? null : feature.getId());
        PermissionEntity permission = permissionReferenceService.requireForUpdate(form.getPermissionId());
        boolean sameFeature = feature != null && Objects.equals(permission.getFeatureId(), feature.getId());
        boolean sameApplication = feature == null && permission.getFeatureId() == null
                && Objects.equals(permission.getAppId(), form.getAppId());
        if (!sameFeature && !sameApplication) {
            throw new BizException(ResultEnum.PARAM_ERROR, "菜单入口权限必须属于所选功能");
        }
        entity.setLevel(form.getLevel());
        entity.setParentId(form.getParentId() != null ? form.getParentId() : 0L);
        entity.setAppId(form.getAppId());
        entity.setIcon(form.getIcon());
        entity.setDescription(form.getDescription());
        entity.setSort(form.getSort() != null ? form.getSort() : 99);
        if (form.getId() == null) {
            entity.setEnabled(enabled == null || enabled);
            if (mapper.insert(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
            if (catalog != null) {
                catalog.menus().put(entity.getId(), entity);
            }
        } else {
            // 普通编辑不改启停。编排与安装已在同一事务内锁定并核对整个目录。
            if (enabled != null) {
                entity.setEnabled(enabled);
            }
            entity.setUpdateTime(LocalDateTime.now());
            entity.setUpdateUser(currentUserContext.isLogin() ? currentUserContext.getUserId() : null);
            if (mapper.updateAllColumns(entity) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "菜单已被其他用户修改");
            }
        }
        return entity.getId();
    }

    private Map<Long, MenuEntity> lockMenuAndParent(MenuSaveForm form) {
        // 挂接子页与修改、删除分组竞争同一行。按 ID 顺序锁当前菜单和目标分组，等待后再判断层级。
        List<Long> ids = Stream.of(form.getId(), form.getParentId())
                .filter(id -> id != null && id != 0).distinct().toList();
        return ids.isEmpty() ? Map.of() : mapper.selectForUpdate(ids).stream().collect(Collectors.toMap(MenuEntity::getId, menu -> menu));
    }

    /** 外链只允许浏览器可导航的绝对 HTTP(S) 地址，禁止可执行协议和内嵌凭据。 */
    static String validateExternalUrl(String rawExternalUrl) {
        if (rawExternalUrl == null || rawExternalUrl.isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "外部链接菜单必须填写链接地址");
        }
        String externalUrl = rawExternalUrl.trim();
        try {
            URI uri = new URI(externalUrl);
            String scheme = uri.getScheme();
            boolean supportedScheme = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
            if (!uri.isAbsolute() || !supportedScheme || uri.getRawAuthority() == null
                    || uri.getRawAuthority().isBlank()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "外部链接必须是绝对 HTTP 或 HTTPS 地址");
            }
            // 国际化域名等地址可能无法拆分 userInfo，仍要拒绝原始授权段中的凭据分隔符。
            if (uri.getRawAuthority().contains("@")) {
                throw new BizException(ResultEnum.PARAM_ERROR, "外部链接不能包含账号密码");
            }
            return externalUrl;
        } catch (URISyntaxException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "外部链接格式无效");
        }
    }

    public void deleteById(MenuCommandForm form) {
        var menu = lockCommandTargets(List.of(form)).getFirst();
        requireLocalBinding(menu, null);
        requireOtherPublishedEntry(menu);
        // 仅删除本次确认的单行。前端先逐项删除选中的页面，剩余或并发新增的子页仍阻止分组删除。
        requireNoChildren(form.id(), "分组下仍有子页面，请先移出或删除子页面");
        if (mapper.deleteById(form.id()) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "菜单已被其他用户删除，请刷新后重试");
        }
    }

    /** 持有菜单行锁后再核对安装归属。删除后即使以原编码重建也无法恢复原来的落地身份。 */
    private void requireLocalBinding(MenuEntity menu, LockedCatalog catalog) {
        var installed = catalog == null ? ownership.installedMenuIds(menu.getAppId()) : catalog.installed();
        if (installed.contains(menu.getId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "方案安装的菜单不能删除或改绑，请调整位置、显示属性或停用");
        }
    }

    /** 同版复核仍要求存在一个有效登记入口。锁定功能行后重读其余入口，避免同时删除两个最后入口。 */
    private void requireOtherPublishedEntry(MenuEntity menu) {
        if (menu.getFeatureId() != null && mapper.lockPublishedFeature(menu.getFeatureId()) != null && mapper.lastPublishedEntry(menu.getId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, LAST_PUBLISHED_ENTRY);
        }
    }

    private void requireNoChildren(Long id, String message) {
        if (mapper.selectCount(new LambdaQueryWrapper<MenuEntity>().eq(MenuEntity::getParentId, id)) > 0) {
            throw new BizException(ResultEnum.FOREIGN_KEY_CONFLICT, message);
        }
    }

    public void updateEnabled(List<MenuCommandForm> items, boolean enabled) {
        List<MenuEntity> changed = lockCommandTargets(items).stream()
                .filter(menu -> !Objects.equals(menu.getEnabled(), enabled)).toList();
        if (changed.isEmpty()) {
            return;
        }
        Long updateUser = currentUserContext.isLogin() ? currentUserContext.getUserId() : null;
        if (mapper.updateEnabled(changed, enabled, LocalDateTime.now(), updateUser) != changed.size()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "菜单状态已发生变化，请刷新后重新确认");
        }
    }

    /** 与保存共用按 ID 升序的行锁。先核对整批版本，再跳过状态相同的行，避免旧确认覆盖新配置。 */
    private List<MenuEntity> lockCommandTargets(List<MenuCommandForm> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择菜单");
        }
        Map<Long, Integer> versions = new LinkedHashMap<>();
        for (MenuCommandForm item : items) {
            if (item == null || item.id() == null || item.version() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "菜单ID和版本不能为空");
            }
            if (versions.put(item.id(), item.version()) != null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "请勿重复选择同一菜单");
            }
        }
        List<MenuEntity> locked = mapper.selectForUpdate(List.copyOf(versions.keySet()));
        if (locked.size() != versions.size()) {
            throw new BizException(ResultEnum.NOT_FOUND, "菜单不存在，请刷新后重新确认");
        }
        for (MenuEntity menu : locked) {
            if (!Objects.equals(versions.get(menu.getId()), menu.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "菜单已被其他用户修改，请刷新后重新确认");
            }
        }
        return locked;
    }
}
