import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import AuditLogFilter, { AuditLogTimeSummary } from '../common/AuditLogFilter';
import { useAuditLogListQuery } from '../common/useAuditLogListQuery';
import ListPage from '@/domain/common/page/list/ListPage';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { scriptApi } from './api';
import { scriptQueryKeys } from './queryKeys';
import type { ScriptLogListItem, ScriptStatus } from './types';
import './scriptConsole.css';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const DETAIL_KEY = componentKeys.scriptLogDetail;
const statusColor = { SUCCESS: 'success', ERROR: 'error', TIMEOUT: 'warning' } as const;
const columnFeatures: ListColumnFeatures = {
  id: { label: '日志 ID', filter: { type: 'number' }, sorter: true },
  scriptName: { label: '脚本', filter: { type: 'string' } },
  executeStatus: {
    label: '状态',
    filter: {
      type: 'enum',
      options: ['SUCCESS', 'ERROR', 'TIMEOUT'].map((value) => ({ label: value, value })),
    },
  },
  transactionMode: {
    label: '执行模式',
    filter: {
      type: 'enum',
      options: [
        { label: '原子事务', value: 'ATOMIC' },
        { label: '非事务', value: 'NON_ATOMIC' },
      ],
    },
  },
  transactionResult: {
    label: '事务结果',
    filter: {
      type: 'enum',
      options: [
        { label: '已提交', value: 'COMMITTED' },
        { label: '已回滚', value: 'ROLLED_BACK' },
        { label: '结果未知', value: 'UNKNOWN' },
        { label: '不适用', value: 'NOT_APPLICABLE' },
      ],
    },
  },
  executeDuration: { label: '耗时', filter: { type: 'number' }, sorter: true },
  createName: { label: '执行人', filter: { type: 'string' } },
  createIp: { label: 'IP', filter: { type: 'string' } },
  createTime: { label: '执行时间', filter: { type: 'date' }, sorter: true },
};

export default function ScriptLogPage(props: PageComponentProps) {
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const list = useAuditLogListQuery({
    queryKey: scriptQueryKeys.logList,
    queryFn: scriptApi.logListPage,
    startField: 'startTime',
  });

  const columns: ColumnsType<ScriptLogListItem> = [
    {
      ellipsis: true,
      title: '日志 ID',
      dataIndex: 'id',
      width: 210,
      fixed: 'left',
      render: (value, record) => (
        <Button
          type="link"
          size="small"
          onClick={() => openBillTab(props.appNumber, DETAIL_KEY, record.id, OperationType.VIEW)}
        >
          {value}
        </Button>
      ),
    },
    {
      ellipsis: true,
      title: '脚本',
      dataIndex: 'scriptName',
      render: (value) => value || '临时脚本',
    },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'executeStatus',
      width: 100,
      render: (value: ScriptStatus) => <Tag color={statusColor[value]}>{value}</Tag>,
    },
    { ellipsis: true, title: '执行模式', dataIndex: 'transactionMode', width: 130 },
    { ellipsis: true, title: '事务结果', dataIndex: 'transactionResult', width: 140 },
    {
      ellipsis: true,
      title: '耗时',
      dataIndex: 'executeDuration',
      width: 100,
      render: (value) => `${value} ms`,
    },
    { ellipsis: true, title: '执行人', dataIndex: 'createName', width: 130 },
    { ellipsis: true, title: 'IP', dataIndex: 'createIp', width: 140 },
    { ellipsis: true, title: '执行时间', dataIndex: 'createTime', width: 180 },
  ];
  return (
    <ListPage<ScriptLogListItem>
      {...props}
      title="脚本执行记录"
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={list.onRefresh}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索脚本名称/内容"
      expandedFilterFields={['executeStatus', 'transactionMode']}
      filterSummary={<AuditLogTimeSummary label="执行时间" {...list.timeFilterProps} />}
      filterContent={<AuditLogFilter label="执行时间" {...list.timeFilterProps} />}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      onRefresh={list.onRefresh}
      rowKey="id"
      columns={columns}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={list.records}
    />
  );
}
