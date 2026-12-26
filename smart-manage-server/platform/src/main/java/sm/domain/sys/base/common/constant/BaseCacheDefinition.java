package sm.domain.sys.base.common.constant;

import java.util.function.Predicate;

import com.alicp.jetcache.anno.CacheType;

/** 系统管理应用缓存的唯一受控定义。 */
public record BaseCacheDefinition(String name, String displayName, CacheType cacheType,
        String description, long expireSeconds, boolean sensitiveValue, LookupType lookupType, Predicate<String> logicalKey) {

    /** 目录只声明业务标识类型，具体格式由各缓存的逻辑键规则统一校验。 */
    public enum LookupType {
        USER_ID, CATEGORY_NUMBER, FIXED
    }

    /** 系统参数只有一份全量快照，查询和清理均直接定位同一个物理键。 */
    public String fixedPhysicalKey() {
        return lookupType == LookupType.FIXED ? name + BaseCacheName.ALL_KEY : null;
    }

    /** JetCache 直接拼接缓存名和逻辑键，单独判断前缀会把相近名称的键也纳入清理范围。 */
    public boolean ownsKey(String physicalKey) {
        return physicalKey != null && physicalKey.startsWith(name)
                && logicalKey.test(physicalKey.substring(name.length()));
    }
}
