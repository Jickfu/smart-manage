package sm.domain.sys.base.permission.constant;

import java.util.Set;

import sm.domain.sys.base.attachmentconfig.constant.AttachmentConfigPermission;
import sm.domain.sys.base.fileconfig.constant.FileConfigPermission;
import sm.domain.sys.base.motto.constant.MottoPermission;
import sm.domain.sys.base.passwordconfig.constant.PasswordConfigPermission;
import sm.domain.sys.base.weakpassword.constant.WeakPasswordPermission;

/** 系统配置中整项仅限内置管理员的权限，角色分配、菜单和实际授权统一使用。按记录限制的注册策略仍由业务服务复核。 */
public final class AdministratorConfigPermissions {
    public static final Set<String> NUMBERS = Set.of(
            MottoPermission.LIST, MottoPermission.DETAIL, MottoPermission.SAVE, MottoPermission.DELETE,
            WeakPasswordPermission.LIST, WeakPasswordPermission.DETAIL, WeakPasswordPermission.SAVE, WeakPasswordPermission.DELETE,
            PasswordConfigPermission.DETAIL, PasswordConfigPermission.SAVE,
            FileConfigPermission.SAVE, AttachmentConfigPermission.SAVE);

    private AdministratorConfigPermissions() {
    }
}
