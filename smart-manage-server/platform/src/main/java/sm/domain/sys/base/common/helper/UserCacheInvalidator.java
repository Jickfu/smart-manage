package sm.domain.sys.base.common.helper;

import java.util.Collection;
import java.util.LinkedHashSet;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.system.helper.CacheHelper;

/** 只清理非认证用户展示缓存；授权和会话有效性不依赖本组件。 */
@Component
@RequiredArgsConstructor
public class UserCacheInvalidator {
    private final CacheHelper cacheHelper;

    public void refreshUsers(Collection<Long> userIds) {
        for (Long userId : new LinkedHashSet<>(userIds)) {
            BaseCacheInvalidator.remove(cacheHelper, BaseCacheCatalog.USER_INFO, userId);
        }
    }

    /** 安全写入已经提交且旧会话已由数据库代际失效，不将展示缓存故障误报为改密失败。 */
    public void tryRefreshUsers(Collection<Long> userIds) {
        BaseCacheInvalidator.afterCommit(cacheHelper, BaseCacheCatalog.USER_INFO, userIds);
    }
}
