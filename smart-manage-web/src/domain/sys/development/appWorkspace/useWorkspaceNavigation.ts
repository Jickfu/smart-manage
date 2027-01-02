import { useState } from 'react';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { getDomainMenu } from '@/domain/common/registry/domainExtensions';
import { useMenuNavigation } from '@/services/useMenuNavigation';
import { openDomainMenu } from '@/services/navigationService';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';
import { appSolutionAccess } from '../appSolution/permissions';
import { billConversionAccess } from '../billConversion/permissions';
import type { WorkspaceKind, WorkspaceResource } from './types';
import type { PlanSummary, ReleaseMode } from './release/types';
import { openReleasePlan } from './release/navigation';

type Destination = 'entity' | 'form' | 'list' | 'management';

export type WorkspaceEditor =
  | {
      kind: 'REPORT';
      application: string;
      id?: string;
      sourceKey?: string;
      workspaceGroupId?: string;
      workspaceGroupName?: string;
    }
  | { kind: 'HOME'; application: string };

export function useWorkspaceNavigation(appNumber: string) {
  const administrator = useUserStore(selectIsAdministrator);
  const identity = useUserStore(({ userInfo }) =>
    JSON.stringify([userInfo?.id, userInfo?.currentOrgId]),
  );
  const [opened, setOpened] = useState<{ identity: string; editor: WorkspaceEditor }>();
  if (opened && identity !== opened.identity) setOpened(undefined);
  const edit = (editor: WorkspaceEditor) => setOpened({ identity, editor });
  const feedback = useOperationFeedback();
  const menu = useMenuNavigation(appNumber);
  const bill = menu('bill_design', componentKeys.billDesign);
  const rule = menu('bill_conversion', componentKeys.billConversion);
  const solution = menu('app_solution', componentKeys.appSolution);
  const design = getDomainMenu('workflow.design');
  const management = getDomainMenu('workflow.management');
  const designAccess = usePermissionAccess(administrator ? design?.access.prefix : undefined);
  const managementAccess = usePermissionAccess(
    administrator ? management?.access.prefix : undefined,
  );
  const ruleAccess = usePermissionAccess(administrator ? billConversionAccess.prefix : undefined);
  const solutionAccess = usePermissionAccess(administrator ? appSolutionAccess.prefix : undefined);
  const flowAccess = {
    list: !!design && designAccess.can(design.access.permissions.list),
    detail: !!design && designAccess.can(design.access.permissions.detail),
    save: !!design && designAccess.can(design.access.permissions.save),
    management: !!management && managementAccess.can(management.access.permissions.list),
    managementDetail: !!management && managementAccess.can(management.access.permissions.detail),
    loading: !!design && (designAccess.loading || managementAccess.loading),
    error: designAccess.error ?? managementAccess.error,
    refetch() {
      if (!administrator) return;
      if (design) void designAccess.refetch();
      if (management) void managementAccess.refetch();
    },
  };

  function available(kind: WorkspaceKind) {
    return !!{ BILL: bill, RULE: rule, REPORT: true, SOLUTION: solution, FLOW: design }[kind];
  }
  function openFlow(...args: Parameters<typeof openDomainMenu>) {
    void openDomainMenu(...args).then((result) => {
      if (result.status === 'failed') feedback.fromError(result.error, '打开流程页面失败');
      if (result.status === 'capacity-exceeded') feedback.warning('请先关闭部分页面再打开流程');
    });
  }
  function create(
    kind: WorkspaceKind,
    application: string,
    group?: { id: string; name?: string },
    origin?: { sourceKey?: string; objectKind?: 'MASTER_DATA' },
  ) {
    if (!available(kind)) return;
    if (kind === 'REPORT')
      return edit({
        kind,
        application,
        sourceKey: origin?.sourceKey,
        workspaceGroupId: group?.id,
        workspaceGroupName: group?.name,
      });
    const context: Record<string, string> = { application };
    if (group) {
      context.workspaceGroupId = group.id;
      if (group.name) context.workspaceGroupName = group.name;
    }
    if (kind === 'BILL') {
      if (origin?.objectKind) context.objectKind = origin.objectKind;
      return bill?.({ ...context, intent: 'new' });
    }
    if (kind === 'FLOW') {
      if (design && flowAccess.list && flowAccess.save)
        openFlow(design, { operationType: OperationType.ADDNEW, context });
      return;
    }
    if (kind === 'RULE' && origin?.sourceKey) context.sourceKey = origin.sourceKey;
    const key = kind === 'RULE' ? componentKeys.billConversionEdit : componentKeys.appSolutionEdit;
    useWorkbenchStore.getState().openAddNewTab(appNumber, key, context);
  }

  function open(row: WorkspaceResource, view?: Destination, bindingId?: string) {
    if (!available(row.kind) || row.status === 'CODE') return;
    if (row.kind === 'REPORT')
      return edit({ kind: 'REPORT', application: row.application, id: row.resourceId });
    if (row.kind === 'BILL') {
      return bill?.({
        objectKey: row.number,
        ...(view ? { view } : {}),
        ...(bindingId ? { bindingId } : {}),
      });
    }
    const context = bindingId ? { bindingId, revision: generateUUID() } : undefined;
    if (row.kind === 'FLOW') {
      if (!flowAccess.list) return;
      if (view === 'management') {
        if (management && flowAccess.management)
          openFlow(management, {
            context: { definitionId: row.resourceId, definitionName: row.name },
          });
      } else if (design && flowAccess.detail)
        openFlow(design, {
          operationType: flowAccess.save ? OperationType.EDIT : OperationType.VIEW,
          billId: row.resourceId,
          context,
        });
      return;
    }
    const conversion = row.kind === 'RULE';
    const editable = conversion
      ? ruleAccess.can(billConversionAccess.permissions.save)
      : solutionAccess.can(appSolutionAccess.permissions.save);
    useWorkbenchStore
      .getState()
      .openBillTab(
        appNumber,
        conversion ? componentKeys.billConversionEdit : componentKeys.appSolutionEdit,
        row.resourceId,
        editable ? OperationType.EDIT : OperationType.VIEW,
        conversion ? context : undefined,
      );
  }
  return {
    available,
    newPlan: (
      application: string,
      mode: ReleaseMode,
      appName: string,
      selected?: WorkspaceResource,
    ) =>
      openReleasePlan(
        appNumber,
        application,
        mode,
        appName,
        selected ? selected.kind + ':' + selected.number : undefined,
      ),
    openPlan: (plan: PlanSummary, editable: boolean) =>
      useWorkbenchStore
        .getState()
        .openBillTab(
          appNumber,
          componentKeys.appReleasePlan,
          plan.id,
          editable && plan.status !== 'SUCCESS' ? OperationType.EDIT : OperationType.VIEW,
        ),
    editor: opened?.editor,
    closeEditor: () => setOpened(undefined),
    home: (application: string) => edit({ kind: 'HOME', application }),
    openReport: (application: string, id: string) => edit({ kind: 'REPORT', application, id }),
    openDesign: (objectKey: string) => bill?.({ objectKey }),
    create,
    open,
    flowAccess,
    ruleAccess,
    solutionAccess,
    compose: (context: Record<string, string>) => solution?.({ ...context, intent: 'compose' }),
    install: (fromApplication?: string) =>
      solution?.({ intent: 'install', ...(fromApplication ? { fromApplication } : {}) }),
    solutions: (application: string) => solution?.({ application }),
  };
}
