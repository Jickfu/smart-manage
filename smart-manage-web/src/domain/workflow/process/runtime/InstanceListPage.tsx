import { Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useProcessListAccess } from '../useProcessListAccess';
import { instanceAccess } from './permissions';
import { historyAccess } from './history/permissions';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { runtimeApi, runtimeKeys } from './api';
import { instanceLabel, phaseLabels } from './presentation';
import type { FlowInstance } from './types';
import { useInstanceLink } from './useInstanceLink';

const commonFeatures: ListColumnFeatures = {
  number: { label: '单据编号', filter: { type: 'string' }, sorter: true },
  definitionName: { label: '流程名称', filter: { type: 'string' }, sorter: true },
  applicantName: { label: '申请人', filter: { type: 'string' }, sorter: true },
  createTime: { label: '发起时间', filter: { type: 'date' }, sorter: true },
};
const activeFeatures: ListColumnFeatures = {
  ...commonFeatures,
  status: {
    label: '状态',
    filter: {
      type: 'enum',
      options: (['RUNNING', 'SUSPENDED'] as const).map((value) => ({
        value,
        label: phaseLabels[value],
      })),
    },
    sorter: true,
  },
};
const historyFeatures: ListColumnFeatures = {
  ...commonFeatures,
  outcome: {
    label: '结果',
    filter: {
      type: 'enum',
      options: (['APPROVED', 'REJECTED', 'WITHDRAWN', 'TERMINATED'] as const).map((value) => ({
        value,
        label: phaseLabels[value],
      })),
    },
    sorter: true,
  },
};

export default function InstanceListPage({
  appNumber,
  active,
  componentKey,
  history = false,
}: PageComponentProps & { history?: boolean }) {
  const scope = history ? 'history' : 'instance';
  const access = useProcessListAccess(history ? historyAccess : instanceAccess);
  const link = useInstanceLink(appNumber);
  const list = useListPageQuery({
    queryKey: runtimeKeys.instances(scope),
    queryFn: (params) => runtimeApi.instances(scope, params),
    enabled: active && access.canList,
  });
  const columns: ColumnsType<FlowInstance> = [
    {
      title: '单据编号',
      dataIndex: 'number',
      width: 194,
      fixed: 'left',
      ellipsis: true,
      render: (number: string, row) => link(row.id, number, row.currentNumber),
    },
    { title: '流程名称', dataIndex: 'definitionName', ellipsis: true },
    { title: '轮次', dataIndex: 'round', width: 74, ellipsis: true },
    { title: '版本', dataIndex: 'publishedVersion', width: 74, ellipsis: true },
    { title: '申请人', dataIndex: 'applicantName', width: 112, ellipsis: true },
    {
      title: history ? '结果' : '状态',
      dataIndex: history ? 'outcome' : 'status',
      width: 110,
      ellipsis: true,
      render: (_value: unknown, row) => (
        <Tag
          color={
            row.status === 'SUSPENDED'
              ? 'warning'
              : row.status === 'RUNNING'
                ? 'processing'
                : row.outcome === 'APPROVED'
                  ? 'success'
                  : 'default'
          }
        >
          {instanceLabel(row)}
        </Tag>
      ),
    },
    {
      title: history ? '结束节点' : '当前节点',
      dataIndex: 'currentNodeName',
      width: 168,
      ellipsis: true,
    },
    { title: '发起时间', dataIndex: 'createTime', width: 172, ellipsis: true },
    {
      title: history ? '结束时间' : '更新时间',
      dataIndex: 'updateTime',
      width: 172,
      ellipsis: true,
    },
    { title: '原因', dataIndex: 'reason', width: 240, ellipsis: true },
  ];
  return (
    <ListPage<FlowInstance>
      title={history ? '历史流程' : '流程实例'}
      columnSettingsKey={componentKey}
      loading={access.loading || isInitialQueryPending(list.query)}
      error={access.error ?? getBlockingQueryError(list.query)}
      onRetry={access.error ? () => void access.refetch() : list.onRefresh}
      total={access.canList ? list.total : 0}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="原单号/完整新单号/流程名称/申请人"
      filterSummary={list.keyword ? `关键字：${list.keyword}` : undefined}
      onRefresh={list.onRefresh}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      rowKey="id"
      columns={columns}
      expandedFilterFields={['createTime', history ? 'outcome' : 'status']}
      columnFeatures={history ? historyFeatures : activeFeatures}
      {...list.columnQueryProps}
      dataSource={access.canList ? list.records : []}
    />
  );
}
