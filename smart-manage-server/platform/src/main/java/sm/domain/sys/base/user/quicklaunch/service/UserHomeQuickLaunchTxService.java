package sm.domain.sys.base.user.quicklaunch.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.entity.UserHomeQuickLaunchEntity;
import sm.domain.sys.base.user.quicklaunch.model.enums.HomeScopeEnum;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class UserHomeQuickLaunchTxService {
    private final UserHomeQuickLaunchMapper mapper;

    void replace(Long userId, Long orgId, boolean administrator, HomeScopeEnum scope, Long appId, List<Long> menuIds) {
        // 与用户任职及角色调整竞争同一行，等待提交后再核对本次选择，失败时保留原偏好。
        if (mapper.lockUser(userId) == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        Set<Long> options = new HashSet<>();
        for (var option : mapper.selectAccessibleOptions(userId, orgId, administrator, appId)) {
            options.add(option.getMenuId());
        }
        if (!options.containsAll(menuIds)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "快捷菜单不存在或当前账号无权访问");
        }
        if (new HashSet<>(menuIds).size() != menuIds.size()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "快捷菜单不能重复");
        }
        mapper.deleteScope(userId, scope, appId);
        for (int menuIndex = 0; menuIndex < menuIds.size(); menuIndex++) {
            UserHomeQuickLaunchEntity entity = new UserHomeQuickLaunchEntity();
            entity.setUserId(userId);
            entity.setScopeType(scope);
            entity.setAppId(appId);
            entity.setMenuId(menuIds.get(menuIndex));
            entity.setSeq(menuIndex + 1);
            if (mapper.insert(entity) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "保存首页快速发起失败");
            }
        }
    }
}
