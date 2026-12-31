import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo, useRef } from 'react';
import { type QueryKey, useQuery, useQueryClient } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { appApi } from './api';
import { appAccess } from './permissions';
import { appQueryKeys } from './queryKeys';
import { appSaveKeys, appSaveKeysForDomain } from './appMutationKeys';
import { cancelInitialMenuReads } from '../menu/menuMutationKeys';

import { appFields, appValues } from './appFields';

/** 应用编辑页 — 独立页形态，无单据状态 */
const AppEditPage = (props: PageComponentProps) => {
  const access = usePermissionAccess(appAccess.prefix);
  const canView = access.can(appAccess.permissions.detail);
  const canSave = access.can(appAccess.permissions.save);
  const { appNumber, tabKey, operationType, billId } = props;
  const queryClient = useQueryClient();
  const refreshKeys = useRef<readonly QueryKey[]>(appSaveKeys);
  const { isAddNew, afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    () => refreshKeys.current,
    canView,
  );

  // 详情查询（仅编辑模式）
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: appQueryKeys.detail(billId),
    queryFn: () => appApi.detail(billId!),
    enabled: !!billId && canView,
  });

  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;

  // Form 初始值，从详情数据派生
  const initialValues = useMemo(() => {
    if (!detail) return {};
    return {
      number: detail.number ?? '',
      name: detail.name ?? '',
      // RefSelector 传整个 domain 对象（包含 id/number/name 供 displayRender 使用）
      domain: detail.domain ?? null,
      icon: detail.icon ?? '',
      iconColor: detail.iconColor ?? '',
      seq: detail.seq ?? undefined,
      description: detail.description ?? '',
    };
  }, [detail]);

  const handleSave = async (values: Record<string, unknown>) => {
    const payload = appValues(values);
    const savedId = await appApi.save({
      ...payload,
      id: billId ?? undefined,
      version: detail?.version,
    });
    // 保留本次提交时的归属变化，回显刷新后详情已指向新领域。
    refreshKeys.current = appSaveKeysForDomain(detail?.domain?.id, payload.domainId);
    return savedId;
  };
  const saveMutation = useCommandMutation({
    mutationFn: handleSave,
    onSuccess: async (savedId) => {
      await cancelInitialMenuReads(queryClient, refreshKeys.current);
      await afterSave(savedId);
    },
  });

  const fields = useMemo(() => appFields(isAddNew), [isAddNew]);
  if (savedWithoutDetail) return null;
  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError =
    access.error ?? (denied ? createAccessDeniedError('没有访问此应用的权限') : null);
  return (
    <EditPage
      snapshot={snapshot}
      access={appAccess}
      title="应用"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={canSave ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      saveBlocked={!canSave}
      closeGuard={{ appNumber, tabKey }}
      loading={access.loading || isInitialQueryPending(detailQuery)}
      error={accessError ?? getBlockingQueryError(detailQuery)}
      onRetry={() => (accessError ? access.refetch() : detailQuery.refetch())}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
};

export default AppEditPage;
