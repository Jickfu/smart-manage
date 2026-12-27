package sm.domain.sys.base.menu.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;

import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 各领域随制品交付页面注册清单。仅校验内部菜单，不扫描业务类、不写入功能目录。 */
@Component
final class MenuPageCatalog {
    private record Page(String componentKey, String featureKey, String pageType, boolean menuEntry) {
    }

    private final Map<String, Page> pages;

    MenuPageCatalog() {
        var registered = new HashMap<String, Page>();
        var json = JsonMapper.builder().build();
        try {
            for (var resource : new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:META-INF/smart-manage/menu-pages.json")) {
                try (var input = resource.getInputStream()) {
                    for (Page page : json.readValue(input, Page[].class)) {
                        if (registered.putIfAbsent(page.componentKey(), page) != null) {
                            throw new IllegalStateException("重复注册页面组件 " + page.componentKey());
                        }
                    }
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("读取菜单页面清单失败", exception);
        }
        if (registered.isEmpty()) {
            throw new IllegalStateException("缺少菜单页面清单");
        }
        pages = Map.copyOf(registered);
    }

    void requireEntry(String component, String featureKey) {
        Page page = pages.get(component);
        if (page == null || !page.menuEntry() || !page.featureKey().equals(featureKey)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "所选页面未注册为当前功能的独立菜单入口，请核对页面配置和前后端版本");
        }
    }
}
