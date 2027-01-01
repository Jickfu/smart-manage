package sm.domain.sys.base.menu.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.domain.model.entity.DomainEntity;
import sm.domain.sys.base.domain.service.DomainReferenceService;
import sm.domain.sys.base.feature.model.entity.FeatureEntity;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.menu.converter.MenuConverter;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuListForm;
import sm.domain.sys.base.menu.model.form.MenuOptionForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.menu.model.form.MenuSelectForm;
import sm.domain.sys.base.menu.model.form.MenuTreeListForm;
import sm.domain.sys.base.menu.model.vo.MenuAppInfoVO;
import sm.domain.sys.base.menu.model.vo.MenuCatalogNodeVO;
import sm.domain.sys.base.menu.model.vo.MenuCreateNewDataVO;
import sm.domain.sys.base.menu.model.vo.MenuDetailVO;
import sm.domain.sys.base.menu.model.vo.MenuListVO;
import sm.domain.sys.base.menu.model.vo.MenuReferenceVO;
import sm.domain.sys.base.menu.model.vo.MenuSelectVO;
import sm.domain.sys.base.menu.model.vo.MenuTreeVO;
import sm.domain.sys.base.menu.model.vo.MenuVO;
import sm.domain.sys.base.permission.model.entity.PermissionEntity;
import sm.domain.sys.base.permission.service.PermissionReferenceService;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/**
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MenuService {
    private static final Map<String, ListSqlQuery.Field> LIST_FIELDS = Map.of(
            "number", ListSqlQuery.string("number", false),
            "name", ListSqlQuery.string("name", false),
            "level", ListSqlQuery.enumeration("level", false),
            "path", ListSqlQuery.string("path", false),
            "component", ListSqlQuery.string("component", false),
            "targetType", ListSqlQuery.enumeration("targetType", false),
            "externalUrl", ListSqlQuery.string("externalUrl", false),
            "externalOpenMode", ListSqlQuery.enumeration("externalOpenMode", false),
            "sort", ListSqlQuery.number("sort", false),
            "enabled", ListSqlQuery.bool("enabled", false));
    private final CurrentUserContext currentUserContext;
    private final MenuMapper mapper;
    private final AppReferenceService appReferenceService;
    private final DomainReferenceService domainReferenceService;
    private final FeatureReferenceService featureReferenceService;
    private final PermissionReferenceService permissionReferenceService;
    private final MenuTxService txService;
    private final MenuConverter converter;

    /**
     * 前端工作区白名单 key：与路径一致（去前导 /、全小写），例如 "/sys/monitor/home" -> "sys/monitor/home"
     */
    private static String toWorkspaceComponentKeyByPath(String path) {
        if (path == null) {
            return null;
        }
        String componentKey = path.trim();
        if (componentKey.isEmpty()) {
            return null;
        }
        if (componentKey.startsWith("/")) {
            componentKey = componentKey.substring(1);
        }
        if (componentKey.isEmpty()) {
            return null;
        }
        return componentKey.toLowerCase(Locale.ROOT);
    }

    public PageData<MenuListVO> listPage(MenuListForm form) {
        LambdaQueryWrapper<MenuEntity> qw = new LambdaQueryWrapper<MenuEntity>();
        qw.eq(form.getAppId() != null, MenuEntity::getAppId, form.getAppId())
                .eq(form.getParentId() != null, MenuEntity::getParentId, form.getParentId());
        if (form.getKeyword() != null && !form.getKeyword().isBlank()) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().trim());
            qw.and(condition -> condition.like(MenuEntity::getNumber, keyword)
                    .or().like(MenuEntity::getName, keyword)
                    .or().like(MenuEntity::getPath, keyword)
                    .or().like(MenuEntity::getExternalUrl, keyword));
        }
        qw.orderByAsc(MenuEntity::getSort).orderByAsc(MenuEntity::getId);
        Page<MenuEntity> result = mapper.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), qw);
        List<MenuListVO> records = result.getRecords().stream().map(converter::toListVO).collect(Collectors.toList());
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), records);
    }

    /**
     * 获取指定应用下的完整菜单集合，供菜单管理左侧树一次性构建层级。
     */
    public List<MenuTreeVO> listByApp(Long appId) {
        List<MenuEntity> entityList = mapper.selectList(new LambdaQueryWrapper<MenuEntity>()
                .eq(MenuEntity::getAppId, appId)
                .orderByAsc(MenuEntity::getLevel)
                .orderByAsc(MenuEntity::getSort)
                .orderByAsc(MenuEntity::getId));
        return assembleTreeRows(entityList, new MenuTreeListForm());
    }

    /**
     * 获取菜单管理树形列表。先限定领域/应用范围，再一次性组装分组与页面，避免分页切断父子关系。
     */
    public List<MenuTreeVO> listTree(MenuTreeListForm form) {
        FeatureEntity selectedFeature = null;
        if (form.getFeatureId() != null) {
            selectedFeature = featureReferenceService.require(form.getFeatureId());
            if (form.getAppId() != null
                    && !Objects.equals(form.getAppId(), selectedFeature.getAppId())) {
                return List.of();
            }
        }
        Long selectedAppId = selectedFeature == null ? form.getAppId() : selectedFeature.getAppId();
        List<AppEntity> apps = appReferenceService.findAll().stream()
                .filter(app -> selectedAppId == null || Objects.equals(app.getId(), selectedAppId))
                .filter(app -> form.getDomainId() == null || Objects.equals(app.getDomainId(), form.getDomainId()))
                .sorted(Comparator.comparing(AppEntity::getSeq).thenComparing(AppEntity::getId)).toList();
        if (apps.isEmpty()) {
            return List.of();
        }

        List<Long> appIds = new ArrayList<>();
        Map<Long, String> appNames = new HashMap<>();
        for (AppEntity app : apps) {
            appIds.add(app.getId());
            appNames.put(app.getId(), app.getName());
        }

        List<MenuEntity> menus = mapper.selectList(new LambdaQueryWrapper<MenuEntity>()
                .in(MenuEntity::getAppId, appIds)
                .orderByAsc(MenuEntity::getAppId)
                .orderByAsc(MenuEntity::getLevel)
                .orderByAsc(MenuEntity::getSort)
                .orderByAsc(MenuEntity::getId));
        return assembleMenuTree(assembleTreeRows(menus, form), appNames);
    }

    /** 菜单管理专用目录，避免页面额外依赖应用管理或功能管理权限。 */
    public List<MenuCatalogNodeVO> catalog() {
        List<DomainEntity> domains = domainReferenceService.findAll().stream()
                .sorted(Comparator.comparing(DomainEntity::getSeq).thenComparing(DomainEntity::getId)).toList();
        List<AppEntity> applications = appReferenceService.findAll().stream()
                .sorted(Comparator.comparing(AppEntity::getDomainId).thenComparing(AppEntity::getSeq)
                        .thenComparing(AppEntity::getId))
                .toList();
        Map<Long, MenuCatalogNodeVO> domainNodes = new HashMap<>();
        List<MenuCatalogNodeVO> roots = new ArrayList<>();
        for (DomainEntity domain : domains) {
            MenuCatalogNodeVO node = new MenuCatalogNodeVO(
                    "DOMAIN", domain.getId(), domain.getNumber(), domain.getName(), new ArrayList<>());
            roots.add(node);
            domainNodes.put(domain.getId(), node);
        }
        for (AppEntity application : applications) {
            MenuCatalogNodeVO parent = domainNodes.get(application.getDomainId());
            if (parent == null) {
                throw new BizException(ResultEnum.CONFIG_ERROR, "应用缺少所属领域：" + application.getId());
            }
            MenuCatalogNodeVO node = new MenuCatalogNodeVO(
                    "APPLICATION", application.getId(), application.getNumber(),
                    application.getName(), new ArrayList<>());
            parent.getChildren().add(node);
        }
        return roots;
    }

    /** 分组影响数按应用内完整数据计算，只有自身命中全部筛选条件的行才可参与批量操作。 */
    private List<MenuTreeVO> assembleTreeRows(List<MenuEntity> menus, MenuTreeListForm form) {
        ListSqlQuery listQuery = ListSqlQuery.of(form, LIST_FIELDS);
        String keyword = form.getKeyword() == null ? "" : form.getKeyword().trim().toLowerCase(Locale.ROOT);
        Set<Long> matchedIds = new HashSet<>();
        Set<Long> requiredParents = new HashSet<>();
        Map<Long, Integer> childCounts = new HashMap<>();
        for (MenuEntity menu : menus) {
            boolean child = menu.getLevel() == MenuLevelEnum.PAGE && menu.getParentId() != null && menu.getParentId() > 0;
            if (child) {
                childCounts.merge(menu.getParentId(), 1, Integer::sum);
            }
            if (form.getFeatureId() != null && (menu.getLevel() != MenuLevelEnum.PAGE
                    || !Objects.equals(menu.getFeatureId(), form.getFeatureId()))) {
                continue;
            }
            if (matchesKeyword(menu, keyword) && listQuery.conditions().stream().allMatch(condition -> matches(menu, condition))) {
                matchedIds.add(menu.getId());
                if (child) {
                    requiredParents.add(menu.getParentId());
                }
            }
        }
        List<MenuTreeVO> rows = new ArrayList<>();
        for (MenuEntity menu : menus) {
            boolean matched = matchedIds.contains(menu.getId());
            if (matched || requiredParents.contains(menu.getId())) {
                MenuTreeVO row = converter.toTreeVO(menu);
                row.setContextOnly(!matched);
                row.setChildCount(childCounts.getOrDefault(menu.getId(), 0));
                rows.add(row);
            }
        }
        return rows;
    }

    private boolean matchesKeyword(MenuEntity menu, String keyword) {
        return keyword.isEmpty()
                || containsKeyword(menu.getNumber(), keyword) || containsKeyword(menu.getName(), keyword)
                || containsKeyword(menu.getPath(), keyword) || containsKeyword(menu.getExternalUrl(), keyword);
    }

    private boolean containsKeyword(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }

    private boolean matches(MenuEntity menu, ListSqlQuery.Condition condition) {
        Object rawValue = switch (condition.column()) {
            case "number" -> menu.getNumber();
            case "name" -> menu.getName();
            case "level" -> menu.getLevel();
            case "path" -> menu.getPath();
            case "component" -> menu.getComponent();
            case "targetType" -> menu.getTargetType();
            case "externalUrl" -> menu.getExternalUrl();
            case "externalOpenMode" -> menu.getExternalOpenMode();
            case "sort" -> menu.getSort();
            case "enabled" -> menu.getEnabled();
            default -> null;
        };
        String text = rawValue == null ? "" : String.valueOf(rawValue);
        String expected = condition.value() == null ? "" : String.valueOf(condition.value());
        int comparison = rawValue instanceof Number && condition.value() instanceof Number
                ? new java.math.BigDecimal(text).compareTo((java.math.BigDecimal) condition.value())
                : text.compareTo(expected);
        return switch (condition.operator()) {
            case EMPTY -> rawValue == null || text.isEmpty();
            case NOT_EMPTY -> rawValue != null && !text.isEmpty();
            case IN -> condition.values().stream().anyMatch(value -> String.valueOf(value).equals(text));
            case CONTAINS -> text.contains(expected);
            case NOT_CONTAINS -> !text.contains(expected);
            case STARTS_WITH -> text.startsWith(expected);
            case ENDS_WITH -> text.endsWith(expected);
            case EQ -> comparison == 0;
            case NE -> comparison != 0;
            case GT -> comparison > 0;
            case GE -> comparison >= 0;
            case LT -> comparison < 0;
            case LE -> comparison <= 0;
            default -> false;
        };
    }

    /** 按分组、页面两层结构组装 Ant Design Table 可直接消费的 children 数据。 */
    private List<MenuTreeVO> assembleMenuTree(List<MenuTreeVO> menus, Map<Long, String> appNames) {
        List<MenuTreeVO> roots = new ArrayList<>();
        Map<Long, MenuTreeVO> groups = new HashMap<>();
        List<MenuTreeVO> pages = new ArrayList<>();
        for (MenuTreeVO node : menus) {
            node.setAppName(appNames.get(node.getAppId()));
            if (node.getLevel() == MenuLevelEnum.CATEGORY.getCode()) {
                node.setChildren(new ArrayList<>());
                roots.add(node);
                groups.put(node.getId(), node);
            } else if (node.getLevel() == MenuLevelEnum.PAGE.getCode()) {
                pages.add(node);
            } else {
                throw new BizException(ResultEnum.CONFIG_ERROR, "菜单层级配置无效：" + node.getId());
            }
        }

        for (MenuTreeVO page : pages) {
            if (page.getParentId() == null || page.getParentId() == 0) {
                roots.add(page);
                continue;
            }
            MenuTreeVO parent = groups.get(page.getParentId());
            if (parent == null) {
                throw new BizException(ResultEnum.CONFIG_ERROR, "页面菜单缺少父分组：" + page.getId());
            }
            parent.getChildren().add(page);
        }
        // 查询为保证父分组先于子页面按层级排序，组装完成后再统一恢复根节点业务排序。
        roots.sort(Comparator.comparing(MenuTreeVO::getSort, Comparator.nullsLast(Integer::compareTo))
                .thenComparing(MenuTreeVO::getId));
        return roots;
    }

    /**
     * 基础资料选择：分页查询菜单。
     * 支持按应用、层级、排除自身、是否启用、关键词过滤；按 sort、id 排序。
     */
    public PageData<MenuSelectVO> select(MenuSelectForm form) {
        LambdaQueryWrapper<MenuEntity> wrapper = new LambdaQueryWrapper<MenuEntity>();
        wrapper.eq(form.getAppId() != null, MenuEntity::getAppId, form.getAppId())
                .eq(form.getLevel() != null, MenuEntity::getLevel, form.getLevel())
                .ne(form.getExcludeId() != null, MenuEntity::getId, form.getExcludeId())
                .eq(form.getEnabled() != null, MenuEntity::getEnabled, form.getEnabled());
        if (form.getKeyword() != null && !form.getKeyword().isBlank()) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().trim());
            wrapper.and(condition -> condition.like(MenuEntity::getNumber, keyword)
                    .or().like(MenuEntity::getName, keyword));
        }
        wrapper.orderByAsc(MenuEntity::getSort).orderByAsc(MenuEntity::getId);
        Page<MenuEntity> result = mapper.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), wrapper);
        List<MenuSelectVO> records = result.getRecords().stream().map(converter::toSelectVO).collect(Collectors.toList());
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), records);
    }

    public PageData<MenuReferenceVO> appOptions(MenuOptionForm form) {
        return optionPage(mapper.selectAppOptions(new Page<>(form.getPageNum(), form.getPageSize()), form));
    }

    public PageData<MenuReferenceVO> featureOptions(MenuOptionForm form) {
        requireOptionApp(form);
        var options = mapper.selectFeatureOptions(new Page<>(form.getPageNum(), form.getPageSize()), form);
        assemblePublishedPages(form.getAppId(), options.getRecords());
        return optionPage(options);
    }

    private Map<Long, MenuMapper.PublishedPage> publishedPages(Long appId) {
        return mapper.publishedPages(appId).stream()
                .collect(Collectors.toMap(MenuMapper.PublishedPage::featureId, item -> item));
    }

    /** 候选、编辑回显和工作台使用同一发布目录。功能自定义名与发布页面标题独立。 */
    private void assemblePublishedPages(Long appId, List<MenuReferenceVO> features) {
        if (features.isEmpty()) {
            return;
        }
        var pages = publishedPages(appId);
        for (var feature : features) {
            var page = pages.get(feature.getId());
            if (page == null) {
                continue;
            }
            if ("REPORT".equals(page.kind())) {
                feature.setReportKey(page.objectKey());
                feature.setReportName(page.name());
            } else {
                feature.setBillObjectKey(page.objectKey());
                feature.setBillName(page.name());
            }
        }
    }

    public PageData<MenuReferenceVO> permissionOptions(MenuOptionForm form) {
        requireOptionApp(form);
        if (Boolean.TRUE.equals(form.getAppLevel()) == (form.getFeatureId() != null)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择应用级权限或指定所属功能");
        }
        return optionPage(mapper.selectPermissionOptions(new Page<>(form.getPageNum(), form.getPageSize()), form));
    }

    public PageData<MenuReferenceVO> parentOptions(MenuOptionForm form) {
        requireOptionApp(form);
        return optionPage(mapper.selectParentOptions(new Page<>(form.getPageNum(), form.getPageSize()), form));
    }

    private void requireOptionApp(MenuOptionForm form) {
        if (form.getAppId() == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请先选择所属应用");
        }
    }

    private PageData<MenuReferenceVO> optionPage(Page<MenuReferenceVO> page) {
        return PageData.of(page.getTotal(), page.getCurrent(), page.getSize(), page.getRecords());
    }

    /** 获取应用下的菜单。 */
    public MenuVO getUserMenusByAppId(Long userId, Long appId) {
        MenuVO root = new MenuVO();
        root.setRoutes(new ArrayList<>());
        if (userId == null || appId == null) {
            return root;
        }

        MenuAppInfoVO appInfo = mapper.selectAppInfo(appId);
        if (appInfo == null) {
            return root;
        }
        root.setName(appInfo.getAppName());
        root.setIcon(appInfo.getAppIcon());
        if (appInfo.getDomainNumber() != null && !appInfo.getDomainNumber().isBlank()
                && appInfo.getAppNumber() != null && !appInfo.getAppNumber().isBlank()) {
            root.setPath("/" + appInfo.getDomainNumber() + "/" + appInfo.getAppNumber() + "/home");
            root.setComponent(toWorkspaceComponentKeyByPath(root.getPath()));
        }

        List<MenuEntity> entityList = mapper.selectUserMenus(
                userId, currentUserContext.getOrgId(), appId, currentUserContext.isAdministrator());
        var pages = publishedPages(appId);
        Map<Long, MenuVO> categories = new HashMap<>();
        Map<MenuVO, Integer> rootSorts = new IdentityHashMap<>();
        for (MenuEntity menuEntity : entityList) {
            MenuVO menu = new MenuVO();
            menu.setId(menuEntity.getId());
            menu.setNumber(menuEntity.getNumber());
            menu.setName(menuEntity.getName());
            menu.setPath(menuEntity.getPath());
            menu.setComponent(menuEntity.getComponent());
            // 只标记已授权菜单中与当前发布版本匹配的页面，静态页面仍从制品清单解析。
            var page = pages.get(menuEntity.getFeatureId());
            if (page != null && page.objectKey().replace('.', '/').equals(menu.getComponent())) {
                if ("REPORT".equals(page.kind())) {
                    menu.setReportKey(page.objectKey());
                    menu.setReportName(page.name());
                } else {
                    menu.setBillObjectKey(page.objectKey());
                    menu.setBillName(page.name());
                }
            }
            menu.setTargetType(menuEntity.getTargetType());
            menu.setExternalUrl(menuEntity.getExternalUrl());
            menu.setExternalOpenMode(menuEntity.getExternalOpenMode());
            menu.setIcon(menuEntity.getIcon());
            menu.setLevel(menuEntity.getLevel());
            if (MenuLevelEnum.CATEGORY.equals(menuEntity.getLevel())) {
                root.getRoutes().add(menu);
                rootSorts.put(menu, menuEntity.getSort());
                categories.put(menuEntity.getId(), menu);
            } else if (MenuLevelEnum.PAGE.equals(menuEntity.getLevel())) {
                if (menuEntity.getParentId() == null || menuEntity.getParentId() == 0) {
                    root.getRoutes().add(menu);
                    rootSorts.put(menu, menuEntity.getSort());
                    continue;
                }
                MenuVO parent = categories.get(menuEntity.getParentId());
                if (parent != null) {
                    if (parent.getRoutes() == null) {
                        parent.setRoutes(new ArrayList<>());
                    }
                    parent.getRoutes().add(menu);
                }
            }
        }
        // 分组本身没有导航目标。无可见子页面时隐藏分组，仍保留应用首页和根级页面。
        root.getRoutes().removeIf(menu -> menu.getLevel() == MenuLevelEnum.CATEGORY
                && (menu.getRoutes() == null || menu.getRoutes().isEmpty()));
        root.getRoutes().sort(Comparator.comparing(
                rootSorts::get, Comparator.nullsLast(Integer::compareTo)));
        return root;
    }

    /**
     * 按应用编号（t_sys_app.number）获取当前用户在应用下的菜单树。
     * 返回空 root（routes=[]）表示应用不存在或无权限菜单。
     */
    public MenuVO getUserMenusByAppNumber(Long userId, String appNumber) {
        if (appNumber == null || appNumber.isBlank()) {
            MenuVO empty = new MenuVO();
            empty.setRoutes(new ArrayList<>());
            return empty;
        }
        AppEntity app = appReferenceService.findByNumber(appNumber);
        if (app != null && !Boolean.TRUE.equals(app.getEnabled())) {
            app = null;
        }
        Long appId = app == null ? null : app.getId();
        if (appId == null) {
            MenuVO empty = new MenuVO();
            empty.setRoutes(new ArrayList<>());
            return empty;
        }
        return getUserMenusByAppId(userId, appId);
    }

    public MenuDetailVO detail(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "菜单ID不能为空");
        }
        MenuEntity entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "菜单不存在");
        }
        MenuDetailVO vo = converter.toDetailVO(entity);
        AppEntity appEntity = appReferenceService.require(entity.getAppId());
        if (appEntity != null) {
            vo.setApp(toReferenceInfo(appEntity.getId(), appEntity.getNumber(), appEntity.getName()));
        }
        FeatureEntity featureEntity = entity.getFeatureId() == null ? null : featureReferenceService.require(entity.getFeatureId());
        if (featureEntity != null) {
            String featureName = featureEntity.getCustomName() == null || featureEntity.getCustomName().isBlank()
                    ? featureEntity.getDefaultName()
                    : featureEntity.getCustomName();
            MenuReferenceVO feature = toReferenceInfo(featureEntity.getId(), featureEntity.getFeatureKey(), featureName);
            feature.setFeatureKey(featureEntity.getFeatureKey());
            assemblePublishedPages(entity.getAppId(), List.of(feature));
            vo.setFeature(feature);
        }
        // 引用控件需要完整的标识、编码和名称，不能只返回外键 ID。
        if (entity.getParentId() != null && entity.getParentId() > 0) {
            MenuEntity parentEntity = mapper.selectById(entity.getParentId());
            if (parentEntity != null) {
                vo.setParent(toReferenceInfo(
                        parentEntity.getId(), parentEntity.getNumber(), parentEntity.getName()));
            }
        }
        if (entity.getPermissionId() != null) {
            PermissionEntity permissionEntity = permissionReferenceService.require(entity.getPermissionId());
            if (permissionEntity != null) {
                vo.setPermission(toReferenceInfo(
                        permissionEntity.getId(), permissionEntity.getNumber(), permissionEntity.getName()));
            }
        }
        return vo;
    }

    private MenuReferenceVO toReferenceInfo(Long id, String number, String name) {
        MenuReferenceVO info = new MenuReferenceVO();
        info.setId(id);
        info.setNumber(number);
        info.setName(name);
        return info;
    }

    public MenuCreateNewDataVO createNewData() {
        MenuCreateNewDataVO vo = new MenuCreateNewDataVO();
        vo.setParentId(0L);
        vo.setSort(99);
        vo.setEnabled(true);
        return vo;
    }

    @BizLog(value = "保存菜单", recordRequest = false)
    public Long save(MenuSaveForm form) {
        return txService.save(form);
    }

    @BizLog("删除菜单")
    public void deleteById(MenuCommandForm form) {
        txService.deleteById(form);
    }

    @BizLog("启用菜单")
    public void enable(List<MenuCommandForm> items) {
        txService.updateEnabled(items, true);
    }

    @BizLog("禁用菜单")
    public void disable(List<MenuCommandForm> items) {
        txService.updateEnabled(items, false);
    }
}
