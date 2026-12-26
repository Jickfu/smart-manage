package sm.domain.sys.base.user.quicklaunch.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.app.model.vo.AppVO;
import sm.domain.sys.base.app.service.AppService;
import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.enums.HomeScopeEnum;
import sm.domain.sys.base.user.quicklaunch.model.form.QuickLaunchSaveForm;
import sm.domain.sys.base.user.quicklaunch.model.form.QuickLaunchScopeForm;
import sm.domain.sys.base.user.quicklaunch.model.vo.QuickLaunchConfigurationVO;
import sm.domain.sys.base.user.quicklaunch.model.vo.QuickLaunchItemVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

@Service
@RequiredArgsConstructor
public class UserHomeQuickLaunchService {
    private final CurrentUserContext currentUserContext;
    private final AppService appService;
    private final UserHomeQuickLaunchMapper mapper;
    private final UserHomeQuickLaunchTxService txService;

    public List<QuickLaunchItemVO> list(QuickLaunchScopeForm form) {
        if (currentUserContext.getOptionalOrgId() == null) {
            return List.of();
        }
        ScopeContext scopeContext = resolveScope(form);
        return mapper.selectCurrentUserItems(
                currentUserContext.getUserId(),
                currentUserContext.getOrgId(),
                currentUserContext.isAdministrator(),
                scopeContext.scope(),
                scopeContext.appId());
    }

    public QuickLaunchConfigurationVO configuration(QuickLaunchScopeForm form) {
        ScopeContext scopeContext = resolveScope(form);
        List<QuickLaunchItemVO> options = accessibleOptions(scopeContext);
        Set<Long> optionIds = new HashSet<>();
        for (QuickLaunchItemVO option : options) {
            optionIds.add(option.getMenuId());
        }
        List<Long> selectedMenuIds = mapper.selectMenuIds(
                currentUserContext.getUserId(), scopeContext.scope(), scopeContext.appId())
                .stream()
                .filter(optionIds::contains)
                .toList();
        return new QuickLaunchConfigurationVO(options, selectedMenuIds);
    }

    public void save(QuickLaunchSaveForm form) {
        ScopeContext scopeContext = resolveScope(form);
        Map<Long, QuickLaunchItemVO> optionMap = new LinkedHashMap<>();
        for (QuickLaunchItemVO option : accessibleOptions(scopeContext)) {
            optionMap.put(option.getMenuId(), option);
        }

        List<Long> normalizedMenuIds = new ArrayList<>();
        Set<Long> uniqueMenuIds = new HashSet<>();
        for (Long menuId : form.getMenuIds()) {
            if (menuId == null || !optionMap.containsKey(menuId)) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "快捷菜单不存在或当前账号无权访问");
            }
            if (!uniqueMenuIds.add(menuId)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "快捷菜单不能重复");
            }
            normalizedMenuIds.add(menuId);
        }
        txService.replace(
                currentUserContext.getUserId(), scopeContext.scope(), scopeContext.appId(), normalizedMenuIds);
    }

    private ScopeContext resolveScope(QuickLaunchScopeForm form) {
        if (HomeScopeEnum.SYSTEM.equals(form.getScope())) {
            if (form.getAppNumber() != null && !form.getAppNumber().isBlank()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "系统首页不能指定应用");
            }
            return new ScopeContext(HomeScopeEnum.SYSTEM, null);
        }
        if (!HomeScopeEnum.APPLICATION.equals(form.getScope())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "首页范围无效");
        }
        String appNumber = form.getAppNumber() == null ? "" : form.getAppNumber().trim();
        if (appNumber.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "应用首页必须指定应用");
        }
        AppVO app = appService.getUserAppByNumber(currentUserContext.getUserId(), appNumber);
        return new ScopeContext(HomeScopeEnum.APPLICATION, app.getId());
    }

    private List<QuickLaunchItemVO> accessibleOptions(ScopeContext scopeContext) {
        // 选项和已选列表共享可见性条件，一次查询覆盖当前范围内的所有应用。
        Long orgId = currentUserContext.getOptionalOrgId();
        if (orgId == null) {
            return List.of();
        }
        return mapper.selectAccessibleOptions(currentUserContext.getUserId(), orgId,
                currentUserContext.isAdministrator(), scopeContext.appId());
    }

    private record ScopeContext(HomeScopeEnum scope, Long appId) {
    }
}
