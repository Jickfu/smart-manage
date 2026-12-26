import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { cacheApi } from './api';
import { parseCacheEntryIdentity } from './entryIdentity';
import { cacheQueryKeys } from './queryKeys';

const fields: EditField[] = [
  { label: '存储位置', dataIndex: 'storage', type: 'text' },
  { label: '应用缓存', dataIndex: 'cacheName', type: 'text' },
  { label: '数据类型', dataIndex: 'type', type: 'text' },
  { label: '是否截断', dataIndex: 'truncatedLabel', type: 'text' },
  { label: 'Key', dataIndex: 'key', type: 'textarea', fullWidth: true },
  { label: 'Value', dataIndex: 'value', type: 'textarea', fullWidth: true },
];

export default function CacheValuePage(props: PageComponentProps) {
  const entry = useMemo(() => parseCacheEntryIdentity(props.billId ?? ''), [props.billId]);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: cacheQueryKeys.value(props.billId),
    queryFn: ({ signal }) => cacheApi.value(entry, signal),
    // 保活页签只在激活时读取，避免一次缓存清理让后台所有预览同时访问 Redis。
    enabled: props.active && Boolean(props.billId),
    gcTime: 0,
  });
  const initialValues = useMemo(
    () => ({
      ...entry,
      cacheName: entry.cacheName ?? '基础设施缓存',
      type: detailQuery.data?.type,
      truncatedLabel: detailQuery.data?.truncated ? '是（最多 100 项或 64 KiB）' : '否',
      value: detailQuery.data ? JSON.stringify(detailQuery.data.items, null, 2) : '',
    }),
    [detailQuery.data, entry],
  );

  return (
    <EditPage
      title="缓存值"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={OperationType.VIEW}
      loading={detailQuery.isLoading}
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => detailQuery.refetch()}
      headerActions={[
        {
          key: 'refresh',
          label: '刷新',
          loading: detailQuery.isFetching,
          onClick: () => void detailQuery.refetch(),
        },
        { builtin: 'exit' },
      ]}
      onExit={() => useWorkbenchStore.getState().removeContentTab(props.appNumber, props.tabKey)}
    />
  );
}
