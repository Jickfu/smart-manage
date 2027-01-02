import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { appAccess } from '@/domain/sys/base/app/permissions';
import { menuAccess } from '@/domain/sys/base/menu/permissions';
import { billDesignAccess } from '../../billDesign/permissions';
import { billConversionAccess } from '../../billConversion/permissions';
import { billObjectAccess } from '../../billObject/permissions';
import { appWorkspaceAccess } from '../permissions';
import type { PlanForm } from './types';

type Access = Pick<ReturnType<typeof usePermissionAccess>, 'can'>;
const permissions = appWorkspaceAccess.permissions;
const menus = menuAccess.permissions;
const designPermissions = billDesignAccess.permissions;
const rules = billConversionAccess.permissions;

// 计划组合展示多个模块的目录与明细。入口和单独打开的页签都核对同一组读取权限。
export function canReadPlans(
  workspace: Access,
  design: Access,
  rule: Access,
  menu: Access,
  object: Access,
) {
  return (
    [
      permissions.releasePlan,
      permissions.catalog,
      permissions.reportCatalog,
      permissions.report,
      permissions.printTemplates,
      permissions.homeLayout,
      permissions.menus,
    ].every(workspace.can) &&
    [menus.list, menus.detail].every(menu.can) &&
    object.can(billObjectAccess.permissions.list) &&
    [designPermissions.list, designPermissions.detail].every(design.can) &&
    [rules.list, rules.detail].every(rule.can)
  );
}

export function usePlanAccess() {
  const administrator = useUserStore(selectIsAdministrator);
  const workspace = usePermissionAccess(administrator ? appWorkspaceAccess.prefix : undefined);
  const menu = usePermissionAccess(administrator ? menuAccess.prefix : undefined);
  const app = usePermissionAccess(administrator ? appAccess.prefix : undefined);
  const design = usePermissionAccess(administrator ? billDesignAccess.prefix : undefined);
  const rule = usePermissionAccess(administrator ? billConversionAccess.prefix : undefined);
  const object = usePermissionAccess(administrator ? billObjectAccess.prefix : undefined);
  const checks = [workspace, menu, app, design, rule, object];
  // 共享和替换资料仅读取，不申请其发布权。可选流程由参与方在预检和执行时独立核准。
  function canApply(plan: PlanForm) {
    if (
      plan.mode === 'COPY' &&
      (![
        permissions.groups,
        permissions.save,
        permissions.move,
        permissions.createApp,
        permissions.applyMenus,
      ].every(workspace.can) ||
        ![menus.save, menus.enable, menus.disable].every(menu.can) ||
        !app.can(appAccess.permissions.save))
    )
      return false;
    return plan.items.every((item) => {
      if (item.action === 'SHARE' || item.action === 'REPLACE') return true;
      switch (item.kind) {
        case 'BILL':
          return [designPermissions.save, designPermissions.publish].every(design.can);
        case 'RULE':
          return [rules.save, rules.publish].every(rule.can);
        case 'REPORT':
          return [permissions.saveReport, permissions.publishReport].every(workspace.can);
        case 'PRINT':
          return [permissions.savePrintTemplate, permissions.publishPrintTemplate].every(
            workspace.can,
          );
        case 'HOME':
          return [permissions.saveHomeLayout, permissions.publishHomeLayout].every(workspace.can);
        case 'FLOW':
          return true;
      }
    });
  }
  return {
    read: administrator && canReadPlans(workspace, design, rule, menu, object),
    save: workspace.can(permissions.saveReleasePlan),
    execute: workspace.can(permissions.executeRelease),
    backfill: design.can(designPermissions.backfill),
    canApply,
    loading: checks.some((check) => check.loading),
    error: checks.find((check) => check.error)?.error,
    retry: administrator
      ? () => {
          for (const check of checks) void check.refetch();
        }
      : undefined,
  };
}
