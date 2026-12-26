import { useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Result } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import type { PageComponentProps } from '@/domain/common/page/types';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { mottoApi } from './api';
import MottoEditPage from './MottoEditPage';
import { periodLabels, periodOptions } from './mottoPresentation';
import { mottoAccess } from './permissions';
import { mottoQueryKeys, refreshMottoLists } from './queryKeys';
import type { MottoPeriod, MottoVO } from './types';
import './MottoListPage.css';

function columnsWithPeriods(options: typeof periodOptions): ListColumnFeatures {
  return {
    content: { label: '箴言内容', filter: { type: 'string' }, sorter: true },
    period: { label: '时段', filter: { type: 'enum', options }, sorter: true },
    updateTime: { label: '更新时间', filter: { type: 'date' }, sorter: true },
  };
}

export default function MottoListPage(props: PageComponentProps) {
  const isAdministrator = useUserStore(selectIsAdministrator);
  if (!isAdministrator) return <Result status="403" title="仅管理员可维护箴言" />;
  return <MottoManagementList {...props} />;
}

function MottoManagementList(props: PageComponentProps) {
  const queryClient = useQueryClient();
  const { can } = usePermissionAccess(mottoAccess.prefix);
  const confirmOperation = useOperationConfirm();
  const [editingId, setEditingId] = useState<string>();
  const [modalOpen, setModalOpen] = useState(false);
  const list = useListPageQuery({
    queryKey: mottoQueryKeys.lists(),
    queryFn: mottoApi.listPage,
  });
  // 统计独立于分页和当前筛选条件，读取失败时仍保留原有时段筛选。
  const counts = useQuery({
    queryKey: mottoQueryKeys.periodCounts(),
    queryFn: mottoApi.periodCounts,
    meta: { errorPresentation: 'local-initial' },
  });
  const columnFeatures = useMemo(() => {
    const totals = counts.data;
    if (!totals || counts.isError) return columnsWithPeriods(periodOptions);
    return columnsWithPeriods(
      periodOptions.map(({ value, label }) => ({
        value,
        label: label + '（' + (totals.find((item) => item.period === value)?.total ?? 0) + '）',
      })),
    );
  }, [counts.data, counts.isError]);
  const selection = useListSelection(list.records, list.selectionScope);
  const selected = selection.singleSelectedRecord;
  const deleteMutation = useCommandMutation({
    mutationFn: mottoApi.delete,
    successMessage: '删除成功',
    onSuccess: async (_result, { id }) => {
      selection.clearSelection();
      queryClient.removeQueries({ queryKey: mottoQueryKeys.detail(id) });
      await refreshMottoLists(queryClient);
    },
  });
  const openEdit = (id?: string) => {
    setEditingId(id);
    setModalOpen(true);
  };
  const columns: ColumnsType<MottoVO> = [
    {
      title: '箴言内容',
      dataIndex: 'content',
      ellipsis: true,
      render: (content: string, record) =>
        can(mottoAccess.permissions.detail) ? (
          <button
            type="button"
            className="sm-table-link sm-motto-content"
            title={content}
            onClick={() => openEdit(record.id)}
          >
            {content}
          </button>
        ) : (
          content
        ),
    },
    {
      title: '时段',
      dataIndex: 'period',
      ellipsis: true,
      width: 120,
      render: (period: MottoPeriod) => periodLabels[period],
    },
    { title: '更新时间', dataIndex: 'updateTime', ellipsis: true, width: 180 },
  ];

  return (
    <>
      <ListPage<MottoVO>
        {...props}
        title="箴言管理"
        access={mottoAccess}
        loading={list.query.isLoading}
        error={getBlockingQueryError(list.query) as Error | null}
        onRetry={() => list.query.refetch()}
        total={list.total}
        pageNum={list.pageNum}
        pageSize={list.pageSize}
        quickSearchPlaceholder="搜索箴言内容"
        onQuickSearch={list.onSearch}
        onPageChange={list.onPageChange}
        onRefresh={() => {
          selection.clearSelection();
          list.onRefresh();
          void counts.refetch();
        }}
        onAddNew={() => openEdit()}
        toolbarActions={[
          { builtin: 'add' },
          { builtin: 'refresh' },
          {
            key: 'delete',
            label: '删除',
            permission: mottoAccess.permissions.delete,
            danger: true,
            disabled: !selected,
            loading: deleteMutation.isPending,
            onClick: () => {
              if (!selected) return;
              void confirmOperation({
                type: 'delete',
                title: '确认删除箴言？',
                description: `${periodLabels[selected.period]}：${selected.content}\n删除后，头像弹框将不再抽取这条箴言。`,
                confirmText: '删除',
                onConfirm: () =>
                  deleteMutation.mutateAsync({ id: selected.id, version: selected.version }),
              });
            },
          },
        ]}
        rowKey="id"
        columns={columns}
        columnFeatures={columnFeatures}
        expandedFilterFields={['period']}
        {...list.columnQueryProps}
        dataSource={list.records}
        selectMode="checkbox"
        selectedRowKeys={selection.selectedRowKeys}
        onSelectChange={selection.setSelectedRowKeys}
      />
      <MottoEditPage open={modalOpen} mottoId={editingId} onClose={() => setModalOpen(false)} />
    </>
  );
}
