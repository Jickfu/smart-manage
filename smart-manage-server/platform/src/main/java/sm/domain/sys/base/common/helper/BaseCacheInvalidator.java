package sm.domain.sys.base.common.helper;

import java.util.Collection;
import java.util.LinkedHashSet;

import com.alicp.jetcache.CacheResultCode;
import lombok.extern.slf4j.Slf4j;

import sm.domain.sys.base.common.constant.BaseCacheDefinition;
import sm.system.helper.CacheHelper;
import sm.system.util.TransactionUtil;

/** 系统管理应用按目录清理共享缓存，写入节点本地尚未读取过该缓存时也需要删除远端键。 */
@Slf4j
public final class BaseCacheInvalidator {
    private BaseCacheInvalidator() {
    }

    public static void afterCommit(CacheHelper helper, BaseCacheDefinition definition, Collection<?> keys) {
        // 固定本次命令的目标，分类改名时旧编码与新编码都需要清理，未改名只清理一次。
        var targets = new LinkedHashSet<>(keys);
        targets.remove(null);
        if (targets.isEmpty()) {
            return;
        }
        TransactionUtil.afterCommit(() -> {
            for (Object key : targets) {
                try {
                    remove(helper, definition, key);
                } catch (RuntimeException exception) {
                    // 此时数据库已提交。继续处理其他键，避免请求方将缓存故障当成写入失败重试。
                    log.warn("业务写入已提交，缓存清理失败，等待 TTL 重建: cache={}, error={}", definition.name(), exception.getClass().getSimpleName());
                }
            }
        });
    }

    /** 导入批次需要单独统计清理失败，保留严格的删除结果检查。 */
    static void remove(CacheHelper helper, BaseCacheDefinition definition, Object key) {
        var result = helper.getCache(definition.name(), definition.cacheType(), definition.expireSeconds()).REMOVE(key);
        if (result == null || (result.getResultCode() != CacheResultCode.SUCCESS
                && result.getResultCode() != CacheResultCode.NOT_EXISTS)) {
            throw new IllegalStateException("缓存清理失败：" + definition.name());
        }
    }
}
