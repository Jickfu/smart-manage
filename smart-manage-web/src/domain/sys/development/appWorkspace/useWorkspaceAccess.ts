import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { appAccess } from '../../base/app/permissions';
import { menuAccess } from '../../base/menu/permissions';
import { appSolutionAccess } from '../appSolution/permissions';
import { billConversionAccess } from '../billConversion/permissions';
import { billDesignAccess } from '../billDesign/permissions';
import { billObjectAccess } from '../billObject/permissions';
import { appWorkspaceAccess } from './permissions';
import { canReadPlans } from './release/access';
import type { WorkspaceKind, WorkspaceResource } from './types';
import { useWorkspaceNavigation } from './useWorkspaceNavigation';

export const kindLabels = {
  BILL: '业务对象',
  RULE: '单据转换',
  REPORT: '报表',
  FLOW: '审批流程',
  SOLUTION: '应用方案',
} as const;

export function useWorkspaceAccess(appNumber: string) {
  const administrator = useUserStore(selectIsAdministrator);
  const navigation = useWorkspaceNavigation(appNumber);
  const workspace = usePermissionAccess(administrator ? appWorkspaceAccess.prefix : undefined);
  const app = usePermissionAccess(administrator ? appAccess.prefix : undefined);
  const menu = usePermissionAccess(administrator ? menuAccess.prefix : undefined);
  const design = usePermissionAccess(administrator ? billDesignAccess.prefix : undefined);
  const object = usePermissionAccess(administrator ? billObjectAccess.prefix : undefined);
  const { ruleAccess: rule, solutionAccess: solution, flowAccess: flow } = navigation;
  const checks = [workspace, design, object, rule, solution, flow, app, menu];
  const loading = checks.some((check) => check.loading);
  const permissions = appWorkspaceAccess.permissions;
  const canReadMenus =
    workspace.can(permissions.menus) &&
    [menuAccess.permissions.list, menuAccess.permissions.detail].every(menu.can);
  const allowed =
    administrator &&
    [permissions.list, permissions.catalog, permissions.groups].every(workspace.can);
  const plans = canReadPlans(workspace, design, rule, menu, object);
  const savePlan = plans && workspace.can(permissions.saveReleasePlan);
  const designList = design.can(billDesignAccess.permissions.list);
  const codeList = object.can(billObjectAccess.permissions.list);
  const codeDetail = codeList && object.can(billObjectAccess.permissions.detail);
  const catalog = design.can(billDesignAccess.permissions.catalog);
  const reports = {
    catalog: workspace.can(permissions.reportCatalog),
    read: workspace.can(permissions.report),
    save: workspace.can(permissions.saveReport),
    publish: workspace.can(permissions.publishReport),
    home: workspace.can(permissions.homeLayout),
    saveHome: workspace.can(permissions.saveHomeLayout),
    publishHome: workspace.can(permissions.publishHomeLayout),
  };
  const visible = {
    REPORT: reports.catalog,
    BILL: designList || codeList,
    RULE: codeList && rule.can(billConversionAccess.permissions.list),
    FLOW: navigation.available('FLOW') && flow.list,
    SOLUTION: solution.can(appSolutionAccess.permissions.list),
  };
  const kinds = (Object.keys(kindLabels) as WorkspaceKind[]).filter((kind) => visible[kind]);
  let denied: string | undefined;
  if (!allowed) denied = '无权访问应用开发';
  else if (!kinds.length) denied = '没有可查看的开发资源类别';
  const error =
    checks.find((check) => check.error)?.error ??
    (!loading && denied ? createAccessDeniedError(denied) : null);

  // 关联只能由可读取详情的资源发起，关联目标也要独立核验。
  const readable = {
    REPORT: visible.REPORT && reports.read,
    BILL: designList && design.can(billDesignAccess.permissions.detail),
    RULE: visible.RULE && rule.can(billConversionAccess.permissions.detail),
    FLOW: visible.FLOW && flow.detail,
    SOLUTION: visible.SOLUTION && solution.can(appSolutionAccess.permissions.detail),
  };
  const inspect = (row: WorkspaceResource) =>
    row.status === 'CODE' ? codeDetail : readable[row.kind];

  // 列表可见性和打开编辑器所需的权限不同，工作台不能代替原入口授权。
  function canNavigate(kind: WorkspaceKind, action: 'detail' | 'save') {
    if (!visible[kind] || !navigation.available(kind)) return false;
    switch (kind) {
      case 'BILL':
        return designList && catalog && design.can(billDesignAccess.permissions[action]);
      case 'RULE':
        return (
          codeDetail &&
          rule.can(billConversionAccess.permissions.catalog) &&
          rule.can(billConversionAccess.permissions[action])
        );
      case 'REPORT':
        return action === 'detail' ? reports.read : reports.catalog && reports.save;
      case 'FLOW':
        return flow[action];
      case 'SOLUTION':
        return (
          catalog &&
          solution.can(appSolutionAccess.permissions.catalog) &&
          solution.can(appSolutionAccess.permissions[action])
        );
    }
  }

  return {
    loading,
    error,
    kinds,
    navigation,
    reports,
    scope: [
      ...Object.values(reports),
      designList,
      codeList,
      codeDetail,
      catalog,
      design.can(billDesignAccess.permissions.fieldAccess),
      design.can(billDesignAccess.permissions.saveFieldAccess),
      rule.can(billConversionAccess.permissions.catalog),
      flow.management,
      flow.managementDetail,
      workspace.can(permissions.relations),
      workspace.can(permissions.formulaCatalog),
      plans,
      savePlan,
      canReadMenus,
      ...Object.values(readable),
      ...kinds,
    ],
    inspect,
    plans,
    savePlan,
    designDetail: canNavigate('BILL', 'detail'),
    fieldAccess: readable.BILL && design.can(billDesignAccess.permissions.fieldAccess),
    saveFieldAccess: design.can(billDesignAccess.permissions.saveFieldAccess),
    create: (kind: WorkspaceKind) => canNavigate(kind, 'save'),
    detail: (resource: WorkspaceResource) =>
      resource.status === 'CODE' ? codeDetail : canNavigate(resource.kind, 'detail'),
    saveGroup: workspace.can(permissions.save),
    deleteGroup: workspace.can(permissions.delete),
    move: workspace.can(permissions.move),
    relations: workspace.can(permissions.relations),
    createApp: workspace.can(permissions.createApp) && app.can(appAccess.permissions.save),
    settings: [appAccess.permissions.detail, appAccess.permissions.save].every(app.can),
    changeStatus: (enabled: boolean) =>
      workspace.can(permissions.changeStatus) &&
      app.can(enabled ? appAccess.permissions.enable : appAccess.permissions.disable),
    readiness: canReadMenus && readable.BILL && workspace.can(permissions.readiness),
    initialize: workspace.can(permissions.initialize),
    formulas: {
      visible: workspace.can(permissions.formulaCatalog) && workspace.can(permissions.formulas),
      save: workspace.can(permissions.saveFormula),
      publish: workspace.can(permissions.publishFormula),
      simulate: workspace.can(permissions.simulateFormula),
    },
    menus: canReadMenus,
    saveMenus:
      canReadMenus && workspace.can(permissions.saveMenus) && menu.can(menuAccess.permissions.save),
    applyMenus:
      canReadMenus &&
      workspace.can(permissions.applyMenus) &&
      [
        menuAccess.permissions.save,
        menuAccess.permissions.enable,
        menuAccess.permissions.disable,
      ].every(menu.can),
    install: navigation.available('SOLUTION') && solution.can(appSolutionAccess.permissions.plan),
    retry:
      administrator && checks.some((check) => check.error)
        ? () => {
            for (const check of checks) if (check.error) void check.refetch();
          }
        : undefined,
  };
}

export type WorkspaceAccess = ReturnType<typeof useWorkspaceAccess>;
