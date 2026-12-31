import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { OperationType } from '@/domain/common/page/types';
import { menuApi } from './api';
import { menuAccess } from './permissions';
import { menuQueryKeys } from './queryKeys';
import { cancelInitialMenuReads, menuMutationKeys } from './menuMutationKeys';
import type { PageComponentProps } from '@/domain/common/page/types';

import { menuFields, menuValues, type MenuSelection } from './menuFields';

/** 菜单编辑页，应用、功能、权限和页面目标按作用域联动。 */
const MenuEditPage = (props: PageComponentProps) => {
  const queryClient = useQueryClient();
  const access = usePermissionAccess(menuAccess.prefix);
  const canView = access.can(menuAccess.permissions.detail);
  const canSave = access.can(menuAccess.permissions.save);
  const refreshKeys = (id: string) => menuMutationKeys(canView ? [id] : []);
  const { isAddNew, afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    refreshKeys,
    canView,
  );
  const { appNumber, tabKey, operationType, billId } = props;

  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: menuQueryKeys.detail(billId),
    queryFn: () => menuApi.detail(billId!),
    enabled: !!billId && canView,
  });

  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const [selection, setSelection] = useState<MenuSelection>();
  const current = snapshot.editing && selection ? selection : detail;
  const { fields, targetProblem, onValuesChange } = menuFields(
    isAddNew,
    billId,
    current,
    setSelection,
  );
  const initialValues = useMemo(() => {
    if (!detail) {
      return { sort: 99 };
    }
    return {
      number: detail.number ?? '',
      name: detail.name ?? '',
      level: detail.level ?? undefined,
      app: detail.app ?? null,
      feature: detail.feature ?? null,
      parent: detail.parent ?? null,
      permission: detail.permission ?? null,
      path: detail.path ?? '',
      component: detail.component ?? '',
      targetType: detail.targetType ?? undefined,
      externalUrl: detail.externalUrl ?? '',
      externalOpenMode: detail.externalOpenMode ?? undefined,
      icon: detail.icon ?? '',
      description: detail.description ?? '',
      sort: detail.sort ?? undefined,
    };
  }, [detail]);

  const handleSave = (values: Record<string, unknown>) =>
    menuApi.save({ ...menuValues(values), id: billId ?? undefined, version: detail?.version });
  const saveMutation = useCommandMutation({
    mutationFn: handleSave,
    onSuccess: async (savedId) => {
      await cancelInitialMenuReads(queryClient, refreshKeys(savedId));
      await afterSave(savedId);
      setSelection(undefined);
    },
  });
  if (savedWithoutDetail) return null;

  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError =
    access.error ??
    (denied ? new Error(isAddNew ? '没有新增菜单的权限' : '没有查看菜单的权限') : null);
  const basic = editFormSection('basic', '基本信息', fields);
  if (targetProblem) {
    basic.notice = { key: 'menu-entry-unavailable', type: 'warning', title: targetProblem };
  }
  return (
    <EditPage
      snapshot={snapshot}
      access={menuAccess}
      title="菜单"
      sections={[basic]}
      initialValues={initialValues}
      operationType={canSave ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      loading={access.loading || isInitialQueryPending(detailQuery)}
      error={accessError ?? getBlockingQueryError(detailQuery)}
      onRetry={() => (accessError ? access.refetch() : detailQuery.refetch())}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onValuesChange={(changed, _, form) => onValuesChange(changed, form)}
      onExit={exit}
    />
  );
};

export default MenuEditPage;
