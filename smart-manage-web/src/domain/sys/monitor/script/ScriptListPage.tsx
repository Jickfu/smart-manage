import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { Button } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQueryClient } from '@tanstack/react-query';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { scriptApi } from './api';
import { scriptAccess } from './permissions';
import { scriptQueryKeys } from './queryKeys';
import type { ScriptListItem } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';

const EDIT_KEY = componentKeys.scriptManageEdit;

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' }, sorter: true },
  name: { label: '名称', filter: { type: 'string' }, sorter: true },
  description: { label: '描述', filter: { type: 'string' } },
  updateTime: { label: '更新时间', filter: { type: 'date' }, sorter: true },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};

export default function ScriptListPage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const queryClient = useQueryClient();
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const {
    records,
    total,
    pageNum,
    pageSize,
    keyword,
    query,
    onSearch,
    onPageChange,
    onRefresh,
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    queryKey: scriptQueryKeys.lists(),
    queryFn: scriptApi.listPage,
  });
  const {
    selectedRowKeys: selectedKeys,
    setSelectedRowKeys: setSelectedKeys,
    selectedRecords,
    retainFailed,
  } = useListSelection(records, selectionScope);
  const deleteMutation = useIndividualDeleteMutation(
    (script: Pick<ScriptListItem, 'id' | 'version'>) => scriptApi.delete(script.id, script.version),
    retainFailed,
    scriptQueryKeys.detail,
    () =>
      queryClient.invalidateQueries({ queryKey: scriptQueryKeys.lists() }, { throwOnError: true }),
  );
  const columns: ColumnsType<ScriptListItem> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 180,
      render: (value, record) => (
        <Button
          type="link"
          size="small"
          onClick={() => openBillTab(props.appNumber, EDIT_KEY, record.id, OperationType.EDIT)}
        >
          {value}
        </Button>
      ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', width: 220 },
    { title: '描述', dataIndex: 'description', ellipsis: true },
    { ellipsis: true, title: '更新时间', dataIndex: 'updateTime', width: 180 },
    { ellipsis: true, title: '创建时间', dataIndex: 'createTime', width: 180 },
  ];
  return (
    <ListPage<ScriptListItem>
      {...props}
      title="脚本"
      access={scriptAccess}
      loading={query.isLoading}
      error={getBlockingQueryError(query) as Error | null}
      onRetry={() => query.refetch()}
      total={total}
      pageNum={pageNum}
      pageSize={pageSize}
      quickSearchPlaceholder="搜索编码/名称"
      filterSummary={keyword ? `关键字：${keyword}` : undefined}
      onQuickSearch={onSearch}
      onRefresh={onRefresh}
      onPageChange={onPageChange}
      onAddNew={() => openAddNewTab(props.appNumber, EDIT_KEY)}
      onDelete={() => {
        if (selectedKeys.length === 0) {
          feedback.warning('请选择要删除的脚本');
          return;
        }
        // 确认与执行共用此刻的对象快照，后台刷新不能替换待删除对象或版本。
        const targets = selectedRecords.map((record) => ({
          id: record.id,
          version: record.version,
          number: record.number,
          name: record.name,
        }));
        if (targets.length === 0) return;
        void confirmOperation({
          type: 'delete',
          title: '确认删除选中的脚本？',
          description: `${formatOperationTargets(targets.map((record) => `${record.number} — ${record.name}`))}\n执行历史中的脚本快照不会被删除。`,
          confirmText: '确认删除',
          onConfirm: () => deleteMutation.mutateAsync(targets),
        });
      }}
      rowKey="id"
      columns={columns}
      columnFeatures={columnFeatures}
      {...columnQueryProps}
      dataSource={records}
      selectMode="checkbox"
      selectedRowKeys={selectedKeys}
      onSelectChange={setSelectedKeys}
    />
  );
}
