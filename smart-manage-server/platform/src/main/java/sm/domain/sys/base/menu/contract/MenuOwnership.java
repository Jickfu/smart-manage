package sm.domain.sys.base.menu.contract;

import java.util.Set;

/** 当前已安装目录中的菜单标识，供菜单写入保护和工作台归属展示共用。 */
public interface MenuOwnership {
    Set<Long> installedMenuIds(Long appId);
}
