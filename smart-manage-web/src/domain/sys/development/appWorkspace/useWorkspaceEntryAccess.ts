import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { menuAccess } from '../../base/menu/permissions';
import { billDesignAccess } from '../billDesign/permissions';
import { appWorkspaceAccess } from './permissions';

/** 工作台与跨页定位共用入口条件，安装权限不代表可以检查菜单或单据。 */
export function useWorkspaceEntryAccess(enabled = true) {
  const administrator = useUserStore(selectIsAdministrator);
  const active = administrator && enabled;
  const workspace = usePermissionAccess(active ? appWorkspaceAccess.prefix : undefined);
  const menu = usePermissionAccess(active ? menuAccess.prefix : undefined);
  const design = usePermissionAccess(active ? billDesignAccess.prefix : undefined);
  const permissions = appWorkspaceAccess.permissions;
  const allowed =
    active && [permissions.list, permissions.catalog, permissions.groups].every(workspace.can);
  const canReadMenus =
    workspace.can(permissions.menus) &&
    [menuAccess.permissions.list, menuAccess.permissions.detail].every(menu.can);
  const designList = design.can(billDesignAccess.permissions.list);
  const readiness =
    allowed &&
    canReadMenus &&
    designList &&
    design.can(billDesignAccess.permissions.detail) &&
    workspace.can(permissions.readiness);
  return { administrator, workspace, menu, design, allowed, canReadMenus, designList, readiness };
}
