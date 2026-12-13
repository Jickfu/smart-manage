import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Form,
  Input,
  InputNumber,
  Pagination,
  Select,
  Space,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useQuery } from '@tanstack/react-query';
import type { PageComponentProps } from '@/domain/common/page/types';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { threadDiagnosticApi } from './api';
import { formatCpuUsage } from './formatters';
import { threadDiagnosticAccess } from './permissions';
import { threadDiagnosticQueryKeys } from './queryKeys';
import type { ThreadDiagnosticResult, ThreadItem } from './types';
import './threadDiagnostic.css';

const stateColors: Record<string, string> = {
  RUNNABLE: 'processing',
  BLOCKED: 'error',
  WAITING: 'warning',
  TIMED_WAITING: 'default',
};

export default function ThreadDiagnosticPage({ active }: PageComponentProps) {
  const feedback = useOperationFeedback();
  const [selectedInstanceId, setSelectedInstanceId] = useState<string>();
  const [selectedThreadId, setSelectedThreadId] = useState<number>();
  const [nameFilter, setNameFilter] = useState('');
  const [stateFilter, setStateFilter] = useState<string>();
  const [sampleMillis, setSampleMillis] = useState(1000);
  const [limit, setLimit] = useState(10);
  const [pageNum, setPageNum] = useState(1);
  const [collectedResult, setCollectedResult] = useState<ThreadDiagnosticResult>();
  const { can } = usePermissionAccess(threadDiagnosticAccess.prefix);
  const instancesQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: threadDiagnosticQueryKeys.instances(),
    queryFn: threadDiagnosticApi.instances,
    enabled: active,
    refetchInterval: resourcePollInterval(active ? 10000 : false),
  });
  const effectiveInstanceId =
    selectedInstanceId ?? instancesQuery.data?.find((instance) => instance.current)?.instanceId;
  const snapshot =
    collectedResult?.instanceId === effectiveInstanceId ? collectedResult : undefined;
  const resetSnapshot = () => {
    setCollectedResult(undefined);
    setSelectedThreadId(undefined);
    setPageNum(1);
  };
  const listQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: threadDiagnosticQueryKeys.list(effectiveInstanceId),
    queryFn: () => threadDiagnosticApi.list(effectiveInstanceId),
    enabled: active && Boolean(effectiveInstanceId),
  });
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: threadDiagnosticQueryKeys.detail(effectiveInstanceId, selectedThreadId),
    queryFn: () => threadDiagnosticApi.detail(effectiveInstanceId, selectedThreadId!),
    enabled: active && Boolean(effectiveInstanceId) && selectedThreadId !== undefined && !snapshot,
  });
  const collectMutation = useCommandMutation({
    mutationFn: ({ action }: { action: 'hot' | 'dump' | 'deadlocks' }) =>
      threadDiagnosticApi[action]({
        instanceId: effectiveInstanceId,
        sampleMillis,
        limit,
        maxDepth: action === 'deadlocks' ? 128 : 64,
      }),
    onSuccess: (result) => {
      setCollectedResult(result);
      setSelectedThreadId(result.threads[0]?.id);
      setPageNum(1);
    },
  });

  const displayedResult = snapshot ?? listQuery.data;
  const filteredThreads = useMemo(() => {
    const normalizedName = nameFilter.trim().toLowerCase();
    return (displayedResult?.threads ?? []).filter(
      (thread) =>
        (!normalizedName || thread.name.toLowerCase().includes(normalizedName)) &&
        (!stateFilter || thread.state === stateFilter),
    );
  }, [displayedResult, nameFilter, stateFilter]);
  // 采集结果自带当时的堆栈，不能用同一 ID 的实时查询覆盖历史快照。
  const detailError = snapshot ? null : getBlockingQueryError(detailQuery);
  const selectedThread = snapshot
    ? snapshot.threads.find((thread) => thread.id === selectedThreadId)
    : detailError
      ? undefined
      : detailQuery.data?.threads[0];
  const selectedStackText = selectedThread
    ? selectedThread.stackTrace.length
      ? selectedThread.stackTrace.map((frame) => `at ${frame}`).join('\n')
      : '当前快照没有可用堆栈，请选择线程或重新采集。'
    : '';
  const copyStack = async () => {
    try {
      await navigator.clipboard.writeText(selectedStackText);
      feedback.success('线程栈已复制');
    } catch {
      feedback.error('复制失败，请检查浏览器剪贴板权限');
    }
  };
  const pageSize = 20;
  const effectivePageNum = Math.min(
    pageNum,
    Math.max(1, Math.ceil(filteredThreads.length / pageSize)),
  );
  const pagedThreads = filteredThreads.slice(
    (effectivePageNum - 1) * pageSize,
    effectivePageNum * pageSize,
  );

  return (
    <EditPageShell
      title="线程诊断"
      loading={instancesQuery.isLoading || listQuery.isLoading}
      error={getBlockingQueryError(instancesQuery) ?? getBlockingQueryError(listQuery)}
      onRetry={() =>
        void Promise.all([
          instancesQuery.isEnabled && instancesQuery.refetch(),
          listQuery.isEnabled && listQuery.refetch(),
        ])
      }
      actions={
        <div className="sm-thread-diagnostic-toolbar">
          <Select
            className="sm-thread-diagnostic-instance"
            disabled={collectMutation.isPending}
            value={effectiveInstanceId}
            placeholder="选择在线实例"
            options={(instancesQuery.data ?? []).map((instance) => ({
              value: instance.instanceId,
              label: `${instance.instanceId}${instance.current ? '（当前）' : ''}`,
            }))}
            onChange={(instanceId) => {
              setSelectedInstanceId(instanceId);
              resetSnapshot();
            }}
          />
          <Input
            className="sm-thread-diagnostic-name-filter"
            allowClear
            placeholder="过滤线程名称"
            value={nameFilter}
            onChange={(event) => {
              setNameFilter(event.target.value);
              setPageNum(1);
            }}
          />
          <Select
            className="sm-thread-diagnostic-state-filter"
            allowClear
            placeholder="线程状态"
            value={stateFilter}
            options={['RUNNABLE', 'BLOCKED', 'WAITING', 'TIMED_WAITING', 'NEW', 'TERMINATED'].map(
              (state) => ({ value: state, label: state }),
            )}
            onChange={(value) => {
              setStateFilter(value);
              setPageNum(1);
            }}
          />
          <Button
            type="primary"
            disabled={collectMutation.isPending || !listQuery.isEnabled}
            onClick={() => {
              resetSnapshot();
              void listQuery.refetch();
            }}
          >
            刷新列表
          </Button>
          {can(threadDiagnosticAccess.permissions.collect) && (
            <Space size={10}>
              <Button
                type="primary"
                loading={collectMutation.isPending}
                onClick={() => collectMutation.mutate({ action: 'hot' })}
              >
                采集热点
              </Button>
              <Button
                type="primary"
                loading={collectMutation.isPending}
                onClick={() => collectMutation.mutate({ action: 'deadlocks' })}
              >
                检测死锁
              </Button>
              <Button
                danger
                loading={collectMutation.isPending}
                onClick={() => collectMutation.mutate({ action: 'dump' })}
              >
                全量快照
              </Button>
            </Space>
          )}
        </div>
      }
    >
      <div className="sm-thread-diagnostic">
        <Alert
          type="info"
          showIcon
          title="JDK 原生线程诊断"
          description="展示指定在线实例的平台线程、实时堆栈、CPU 热点和锁信息；采集结果是瞬时快照，不代表持久化监控历史。"
        />
        <Form layout="vertical" variant="underlined" className="sm-edit-form">
          <FormFieldGrid>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                label="采样时间"
                htmlFor="thread-sample-time"
              >
                <InputNumber
                  id="thread-sample-time"
                  className="sm-edit-control-full"
                  suffix="ms"
                  min={200}
                  max={5000}
                  value={sampleMillis}
                  onChange={(value) => setSampleMillis(value ?? 1000)}
                />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                label="热点数量"
                htmlFor="thread-hot-limit"
              >
                <InputNumber
                  id="thread-hot-limit"
                  className="sm-edit-control-full"
                  min={1}
                  max={50}
                  value={limit}
                  onChange={(value) => setLimit(value ?? 10)}
                />
              </Form.Item>
            </FormFieldCell>
          </FormFieldGrid>
        </Form>
        <div className="sm-thread-diagnostic-grid">
          <Card
            className="sm-thread-diagnostic-card"
            title={`线程列表 · ${displayedResult?.instanceId ?? '未选择实例'} · 共 ${filteredThreads.length} 条`}
            extra={
              <Space size={10}>
                <Typography.Text type="secondary">{displayedResult?.sampleTime}</Typography.Text>
                <Pagination
                  size="small"
                  showQuickJumper
                  showLessItems
                  current={effectivePageNum}
                  pageSize={pageSize}
                  total={filteredThreads.length}
                  showSizeChanger={false}
                  onChange={setPageNum}
                />
              </Space>
            }
          >
            <Table<ThreadItem>
              size="small"
              rowKey="id"
              pagination={false}
              dataSource={pagedThreads}
              onRow={(thread) => ({ onClick: () => setSelectedThreadId(thread.id) })}
              columns={[
                { ellipsis: true, title: 'ID', dataIndex: 'id', width: 90 },
                { title: '线程名称', dataIndex: 'name', ellipsis: true },
                {
                  ellipsis: true,
                  title: '状态',
                  dataIndex: 'state',
                  width: 130,
                  render: (state: string, thread) => (
                    <Tag color={thread.deadlocked ? 'error' : stateColors[state]}>{state}</Tag>
                  ),
                },
                {
                  ellipsis: true,
                  title: 'CPU',
                  dataIndex: 'cpuUsage',
                  width: 90,
                  render: formatCpuUsage,
                },
              ]}
            />
          </Card>

          <Card
            className="sm-thread-diagnostic-card"
            title="线程栈详情"
            extra={
              <Button disabled={!selectedThread} onClick={() => void copyStack()}>
                复制
              </Button>
            }
          >
            {detailError ? (
              <RequestErrorState
                error={detailError}
                onRetry={() => {
                  if (detailQuery.isEnabled) void detailQuery.refetch();
                }}
              />
            ) : selectedThread ? (
              <Space className="sm-thread-stack-content" orientation="vertical" size={10}>
                <Space wrap size={10}>
                  <Tag>{selectedThread.id}</Tag>
                  <Tag color={stateColors[selectedThread.state]}>{selectedThread.state}</Tag>
                  <Typography.Text>{selectedThread.name}</Typography.Text>
                </Space>
                {(selectedThread.lockName || selectedThread.lockOwnerName) && (
                  <Alert
                    type="warning"
                    showIcon
                    title={`等待锁：${selectedThread.lockName ?? '-'}；持有线程：${selectedThread.lockOwnerName ?? '-'}`}
                  />
                )}
                <pre className="sm-thread-stack">{selectedStackText}</pre>
              </Space>
            ) : (
              <div className="sm-thread-stack-empty">选择线程后查看当前调用栈。</div>
            )}
          </Card>
        </div>
      </div>
    </EditPageShell>
  );
}
