import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useProcessListAccess } from '../useProcessListAccess';
import { logAccess } from './log/permissions';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { runtimeApi, runtimeKeys } from './api';
import { actionLabel } from './presentation';
import type { FlowLog } from './types';
import { useInstanceLink } from './useInstanceLink';

const columnFeatures: ListColumnFeatures = {
  number: { label: '单据编号', filter: { type: 'string' }, sorter: true },
  nodeName: { label: '所在节点', filter: { type: 'string' }, sorter: true },
  actorName: { label: '操作人', filter: { type: 'string' }, sorter: true },
  createTime: { label: '流转时间', filter: { type: 'date' }, sorter: true },
};

export default function LogListPage({ appNumber, active, componentKey }: PageComponentProps) {
  const access = useProcessListAccess(logAccess);
  const link = useInstanceLink(appNumber);
  const list = useListPageQuery({
    queryKey: runtimeKeys.logs,
    queryFn: runtimeApi.logs,
    enabled: active && access.canList,
  });
  const columns: ColumnsType<FlowLog> = [
    {
      title: '单据编号',
      dataIndex: 'number',
      width: 194,
      fixed: 'left',
      ellipsis: true,
      render: (number: string, row) => link(row.instanceId, number, row.currentNumber),
    },
    { title: '流转时间', dataIndex: 'createTime', width: 176, ellipsis: true },
    { title: '所在节点', dataIndex: 'nodeName', ellipsis: true },
    { title: '操作人', dataIndex: 'actorName', width: 120, ellipsis: true },
    {
      title: '动作',
      dataIndex: 'action',
      width: 160,
      ellipsis: true,
      render: (_value: unknown, row) => actionLabel(row),
    },
    { title: '实例 ID', dataIndex: 'instanceId', width: 210, ellipsis: true },
  ];
  return (
    <ListPage<FlowLog>
      title="流转日志"
      columnSettingsKey={componentKey}
      loading={access.loading || isInitialQueryPending(list.query)}
      error={access.error ?? getBlockingQueryError(list.query)}
      onRetry={access.error ? () => void access.refetch() : list.onRefresh}
      total={access.canList ? list.total : 0}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="原单号/完整新单号/节点/操作人"
      filterSummary={list.keyword ? `关键字：${list.keyword}` : undefined}
      onRefresh={list.onRefresh}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      rowKey="id"
      columns={columns}
      expandedFilterFields={['createTime', 'actorName']}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={access.canList ? list.records : []}
    />
  );
}
