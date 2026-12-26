package sm.domain.sys.base.common.constant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.alicp.jetcache.anno.CacheType;

import sm.domain.sys.base.common.constant.BaseCacheDefinition.LookupType;

/** 业务声明、主动失效和运维展示共同使用的缓存目录。 */
public final class BaseCacheCatalog {
    // @Cached 的过期时间必须是编译期常量，统一使用秒，避免注解与主动创建的缓存采用不同 TTL。
    public static final int USER_INFO_SECONDS = 3600;
    public static final int SYS_PARAM_SECONDS = 1800;
    public static final int BASIC_DATA_OPTIONS_SECONDS = 1800;

    public static final BaseCacheDefinition USER_INFO = new BaseCacheDefinition(
            BaseCacheName.USER_INFO, "用户信息", CacheType.REMOTE, "供审计记录和临时代登录定位用户", USER_INFO_SECONDS, true,
            LookupType.USER_ID, Pattern.compile("[0-9]{1,19}").asMatchPredicate());
    public static final BaseCacheDefinition SYS_PARAM = new BaseCacheDefinition(
            BaseCacheName.SYS_PARAM, "系统参数", CacheType.REMOTE, "供登录保护、消息轮询等读取系统参数", SYS_PARAM_SECONDS, false,
            LookupType.FIXED, BaseCacheName.ALL_KEY::equals);
    public static final BaseCacheDefinition BASIC_DATA_OPTIONS = new BaseCacheDefinition(
            BaseCacheName.BASIC_DATA_OPTIONS, "基础数据选项", CacheType.REMOTE, "按分类编码缓存的下拉选项", BASIC_DATA_OPTIONS_SECONDS, false,
            LookupType.CATEGORY_NUMBER, number -> !number.isBlank() && number.codePointCount(0, number.length()) <= 64);

    public static final List<BaseCacheDefinition> ALL = List.of(
            USER_INFO, SYS_PARAM, BASIC_DATA_OPTIONS);
    public static final Map<String, BaseCacheDefinition> BY_NAME = byName();

    private BaseCacheCatalog() {
    }

    private static Map<String, BaseCacheDefinition> byName() {
        Map<String, BaseCacheDefinition> definitions = new LinkedHashMap<>();
        ALL.forEach(definition -> definitions.put(definition.name(), definition));
        return Map.copyOf(definitions);
    }
}
