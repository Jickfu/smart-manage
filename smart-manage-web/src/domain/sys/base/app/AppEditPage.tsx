import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo, useRef } from 'react';
import { type QueryKey, useQuery, useQueryClient } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { appApi } from './api';
import { appAccess } from './permissions';
import { appQueryKeys } from './queryKeys';
import { appSaveKeys, appSaveKeysForDomain } from './appMutationKeys';
import { cancelInitialMenuReads } from '../menu/menuMutationKeys';
import { domainApi } from '@/domain/sys/base/domain/api';
import type { DomainSelectVO } from '@/domain/sys/base/domain/types';

/** 应用编辑字段定义 */
const createFields = (isAddNew: boolean): EditField[] => [
  {
    label: '编码',
    dataIndex: 'number',
    disabled: !isAddNew,
    type: 'text',
    rules: [{ required: true, message: '编码不能为空' }],
  },
  {
    label: '名称',
    dataIndex: 'name',
    type: 'text',
    rules: [{ required: true, message: '名称不能为空' }],
  },
  {
    label: '所属领域',
    dataIndex: 'domain',
    type: 'ref-selector',
    rules: [{ required: true, message: '所属领域不能为空' }],
    refSelector: defineRefSelector<DomainSelectVO>({
      selectorKey: 'sys-domain',
      modalTitle: '选择所属领域',
      // 使用专用的 select 接口（区别于列表页的 listPage）
      fetchFn: (params) =>
        domainApi.select({
          pageNum: params.pageNum,
          pageSize: params.pageSize,
          keyword: params.keyword,
        }),
      displayRender: (record) => record.name,
      fieldNames: { key: 'id', label: 'name' },
      columns: [
        { title: '编码', dataIndex: 'number', width: 160 },
        { title: '名称', dataIndex: 'name' },
      ],
    }),
  },
  { label: '图标', dataIndex: 'icon', type: 'icon-selector' },
  { label: '图标颜色', dataIndex: 'iconColor', type: 'color' },
  { label: '排序', dataIndex: 'seq', type: 'number' },
  { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
];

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
    const name = (values.name as string).trim();
    const number = (values.number as string).trim();
    // RefSelector 传整个对象，从中提取 domain
    const domain = values.domain as { id: string } | null;
    if (!domain?.id) throw new Error('所属领域不能为空');
    const savedId = await appApi.save({
      id: billId ?? undefined,
      version: detail?.version,
      name,
      number,
      icon: (values.icon as string) ?? '',
      iconColor: (values.iconColor as string) ?? '',
      seq: (values.seq as number) ?? 0,
      description: (values.description as string) ?? '',
      // 雪花 ID 保持字符串，前端不转 Number
      domainId: domain.id,
    });
    // 保留本次提交时的归属变化，回显刷新后详情已指向新领域。
    refreshKeys.current = appSaveKeysForDomain(detail?.domain?.id, domain.id);
    return savedId;
  };
  const saveMutation = useCommandMutation({
    mutationFn: handleSave,
    onSuccess: async (savedId) => {
      await cancelInitialMenuReads(queryClient, refreshKeys.current);
      await afterSave(savedId);
    },
  });

  const fields = useMemo(() => createFields(isAddNew), [isAddNew]);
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
