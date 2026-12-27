import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useCallback, useMemo, useState } from 'react';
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
import { useIsMutating, useQuery } from '@tanstack/react-query';
import type { PageComponentProps } from '@/domain/common/page/types';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useMonitorInstances } from '../runtime/useMonitorInstances';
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

const collectionLabels = { hot: '热点采样', deadlocks: '死锁检测', dump: '全量快照' };
type CollectionAction = keyof typeof collectionLabels;

export default function ThreadDiagnosticPage(props: PageComponentProps) {
  return <ThreadDirectory key={props.context?.revision} {...props} />;
}

function ThreadDirectory({ active, context }: PageComponentProps) {
  const directory = useMonitorInstances(active, 'online', context);
  // 同名实例重启后重建进程内视图，旧选择、未提交输入与在途命令回调都不跨进程复用。
  return (
    <ThreadDiagnosticInstance key={directory.startupId} directory={directory} active={active} />
  );
}

function ThreadDiagnosticInstance({
  directory,
  active,
}: {
  directory: ReturnType<typeof useMonitorInstances>;
  active: boolean;
}) {
  const feedback = useOperationFeedback();
  const [selectedThreadId, setSelectedThreadId] = useState<number>();
  const [nameFilter, setNameFilter] = useState('');
  const [stateFilter, setStateFilter] = useState<string>();
  const [sampleMillis, setSampleMillis] = useState(1000);
  const [limit, setLimit] = useState(10);
  const [pageNum, setPageNum] = useState(1);
  const [collectedResult, setCollectedResult] = useState<
    ThreadDiagnosticResult & { action: CollectionAction }
  >();
  const { can } = usePermissionAccess(threadDiagnosticAccess.prefix);
  const {
    query: instancesQuery,
    loading: directoryLoading,
    error,
    instances,
    selected,
    startupId,
    selectInstance,
    handleTargetError,
  } = directory;
  const instanceId = selected?.instanceId;
  const ready = active && !error && Boolean(instanceId && startupId);
  const canCollect = can(threadDiagnosticAccess.permissions.collect);
  const snapshot = collectedResult?.instanceId === instanceId ? collectedResult : undefined;
  const normalizedName = nameFilter.trim().toLowerCase();
  const matchesThread = useCallback(
    (thread: ThreadItem) =>
      (!normalizedName || thread.name.toLowerCase().includes(normalizedName)) &&
      (!stateFilter || thread.state === stateFilter),
    [normalizedName, stateFilter],
  );
  const resetSnapshot = () => {
    setCollectedResult(undefined);
    setSelectedThreadId(undefined);
    setPageNum(1);
  };
  const listKey = threadDiagnosticQueryKeys.list(instanceId, startupId);
  const collectMutation = useCommandMutation({
    mutationKey: listKey,
    mutationFn: ({ action, targetId }: { action: CollectionAction; targetId: string }) =>
      threadDiagnosticApi[action]({
        instanceId: targetId,
        startupId: startupId!,
        ...(action === 'hot' ? { sampleMillis, limit } : {}),
        maxDepth: action === 'deadlocks' ? 128 : 64,
      }).catch(handleTargetError),
    onSuccess: (result, { action }) => {
      if (result.instanceId !== instanceId) return;
      setCollectedResult({ ...result, action });
      setSelectedThreadId(result.threads.find(matchesThread)?.id);
      setPageNum(1);
    },
  });
  // 采集期间即使切回页签或短暂离线后重选同一进程，也要暂停实时查询和重复采集。
  const collecting = useIsMutating({ mutationKey: listKey, exact: true }) > 0;
  const live = ready && !collecting && !snapshot;
  const listQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: listKey,
    queryFn: ({ queryKey }) =>
      threadDiagnosticApi
        .list(instanceId!, startupId!)
        .catch((error) => handleTargetError(error, queryKey)),
    enabled: live,
  });
  // 单个节点不可达时保留目录和实例选择，允许直接切换到其他在线节点。
  const listError = directory.targetError ?? (snapshot ? null : getBlockingQueryError(listQuery));
  const retryQuery = directory.targetError ? instancesQuery : listQuery;
  const commandsDisabled = !ready || collecting || Boolean(listError);
  const displayedResult = snapshot ?? listQuery.data;
  const filteredThreads = useMemo(
    () => (displayedResult?.threads ?? []).filter(matchesThread),
    [displayedResult, matchesThread],
  );
  // 筛选后被隐藏的线程不能继续展示、复制堆栈，也不再请求其实时详情。
  const visibleThread = filteredThreads.find((thread) => thread.id === selectedThreadId);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: threadDiagnosticQueryKeys.detail(instanceId, startupId, visibleThread?.id),
    queryFn: ({ queryKey }) =>
      threadDiagnosticApi
        .detail(instanceId!, visibleThread!.id, startupId!)
        .catch((error) => handleTargetError(error, queryKey)),
    enabled: live && !listError && Boolean(visibleThread),
  });

  // 采集结果自带当时的堆栈，不能用同一 ID 的实时查询覆盖历史快照。
  const detailError = snapshot ? null : getBlockingQueryError(detailQuery);
  const selectedThread = snapshot
    ? visibleThread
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
  const allThreads = displayedResult?.threads ?? [];
  const owner = selectedThread?.lockOwnerId
    ? allThreads.find((item) => item.id === Number(selectedThread.lockOwnerId))
    : undefined;
  // 仅在当前实时列表或本次采集内定位，避免用实时详情替换快照。目标被过滤时解除筛选。
  const locateThread = (thread: ThreadItem | undefined, resetFilters = false) => {
    const clear = resetFilters || Boolean(thread && !matchesThread(thread));
    if (clear) {
      setNameFilter('');
      setStateFilter(undefined);
    }
    const rows = clear ? allThreads : filteredThreads;
    const index = thread ? rows.indexOf(thread) : 0;
    setSelectedThreadId(thread?.id);
    setPageNum(Math.floor(Math.max(0, index) / pageSize) + 1);
  };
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
      notice={
        instancesQuery.data && !directoryLoading && !instanceId
          ? {
              key: 'thread-no-target',
              type: 'warning',
              title: '未选中在线实例，请重新选择。',
            }
          : {
              key: 'thread-snapshot',
              title:
                '仅展示所选实例的平台线程。热点、死锁和全量快照保留采集时的堆栈，刷新列表后恢复实时查询。',
            }
      }
      loading={directoryLoading || listQuery.isLoading}
      error={error}
      onRetry={() => {
        if (instancesQuery.isEnabled) void instancesQuery.refetch({ cancelRefetch: false });
      }}
      actions={
        <div className="sm-thread-diagnostic-toolbar">
          <Select
            className="sm-thread-diagnostic-instance"
            disabled={collecting}
            value={instanceId}
            placeholder="选择在线实例"
            aria-label="在线实例"
            options={instances.map((item) => ({ value: item.instanceId, label: item.instanceId }))}
            onChange={selectInstance}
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
          {canCollect && (
            <>
              <Button
                type="primary"
                disabled={commandsDisabled}
                loading={collectMutation.isPending && collectMutation.variables?.action === 'hot'}
                onClick={() =>
                  instanceId && collectMutation.mutate({ action: 'hot', targetId: instanceId })
                }
              >
                采集热点
              </Button>
              <Button
                type="primary"
                disabled={commandsDisabled}
                loading={
                  collectMutation.isPending && collectMutation.variables?.action === 'deadlocks'
                }
                onClick={() =>
                  instanceId &&
                  collectMutation.mutate({ action: 'deadlocks', targetId: instanceId })
                }
              >
                检测死锁
              </Button>
            </>
          )}
          <Button
            type="primary"
            disabled={commandsDisabled}
            onClick={() => {
              resetSnapshot();
              // 退出快照会重新启用列表查询，只有原本就在实时模式时才需手动刷新。
              if (listQuery.isEnabled) void listQuery.refetch();
            }}
          >
            刷新列表
          </Button>
          {canCollect && (
            <Button
              danger
              disabled={commandsDisabled}
              loading={collectMutation.isPending && collectMutation.variables?.action === 'dump'}
              onClick={() =>
                instanceId && collectMutation.mutate({ action: 'dump', targetId: instanceId })
              }
            >
              全量快照
            </Button>
          )}
        </div>
      }
    >
      {listError ? (
        <RequestErrorState
          error={listError}
          onRetry={() => {
            if (retryQuery.isEnabled) void retryQuery.refetch({ cancelRefetch: false });
          }}
        />
      ) : (
        <div className="sm-thread-diagnostic">
          {canCollect && (
            <Form
              disabled={commandsDisabled}
              layout="vertical"
              variant="underlined"
              className="sm-edit-form sm-thread-diagnostic-settings"
            >
              <FormFieldGrid>
                <FormFieldCell>
                  <Form.Item
                    className="sm-edit-field-content"
                    label="热点采样时间"
                    htmlFor="thread-sample-time"
                  >
                    <InputNumber
                      id="thread-sample-time"
                      className="sm-edit-control-full"
                      suffix="ms"
                      min={200}
                      max={5000}
                      precision={0}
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
                      precision={0}
                      value={limit}
                      onChange={(value) => setLimit(value ?? 10)}
                    />
                  </Form.Item>
                </FormFieldCell>
              </FormFieldGrid>
            </Form>
          )}
          <div className="sm-thread-diagnostic-grid">
            <Card
              className="sm-thread-diagnostic-card"
              title={`线程列表 · ${filteredThreads.length} 条`}
              extra={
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
              }
            >
              {displayedResult && (
                <Space className="sm-thread-result-source" wrap size={8}>
                  <span>
                    {snapshot ? collectionLabels[snapshot.action] : '实时列表'} ·{' '}
                    {displayedResult.instanceId} · {displayedResult.sampleTime}
                  </span>
                  {snapshot?.action === 'hot' && snapshot.sampleMillis && (
                    <span>实测 {snapshot.sampleMillis} ms</span>
                  )}
                  {snapshot?.action === 'deadlocks' && (
                    <Tag color={allThreads.length ? 'error' : 'success'}>
                      {allThreads.length ? `发现 ${allThreads.length} 个死锁线程` : '未检测到死锁'}
                    </Tag>
                  )}
                  {(normalizedName || stateFilter) && (
                    <>
                      <span>
                        筛选命中 {filteredThreads.length} / {allThreads.length}
                      </span>
                      <Button
                        type="link"
                        size="small"
                        onClick={() => locateThread(visibleThread ?? allThreads[0], true)}
                      >
                        清空筛选
                      </Button>
                    </>
                  )}
                </Space>
              )}
              <Table<ThreadItem>
                size="small"
                rowKey="id"
                pagination={false}
                dataSource={pagedThreads}
                onRow={(thread) => ({ onClick: () => setSelectedThreadId(thread.id) })}
                columns={[
                  {
                    ellipsis: true,
                    title: 'ID',
                    dataIndex: 'id',
                    width: 72,
                    render: (id: number) => (
                      <Button
                        type="link"
                        size="small"
                        onClick={(event) => {
                          event.stopPropagation();
                          setSelectedThreadId(id);
                        }}
                      >
                        {id}
                      </Button>
                    ),
                  },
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
                    width: 72,
                    render: formatCpuUsage,
                  },
                ]}
              />
            </Card>

            <Card
              className="sm-thread-diagnostic-card sm-thread-detail"
              title="线程栈详情"
              extra={
                <Button
                  disabled={!selectedThread?.stackTrace.length}
                  onClick={() => void copyStack()}
                >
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
                    {selectedThread.deadlocked && <Tag color="error">死锁</Tag>}
                  </Space>
                  {(selectedThread.lockName || selectedThread.lockOwnerName) && (
                    <Alert
                      type="warning"
                      showIcon
                      title={`等待锁 ${selectedThread.lockName ?? '-'} · 持有线程 ${selectedThread.lockOwnerName ?? '-'} ${selectedThread.lockOwnerId ?? ''}`}
                      action={
                        owner && (
                          <Button type="link" size="small" onClick={() => locateThread(owner)}>
                            定位持有线程
                          </Button>
                        )
                      }
                    />
                  )}
                  {Boolean(selectedThread.lockedMonitors?.length) && (
                    <div>持有监视器锁 {selectedThread.lockedMonitors.join('、')}</div>
                  )}
                  {Boolean(selectedThread.lockedSynchronizers?.length) && (
                    <div>持有同步器锁 {selectedThread.lockedSynchronizers.join('、')}</div>
                  )}
                  <pre className="sm-thread-stack">{selectedStackText}</pre>
                </Space>
              ) : (
                <div className="sm-thread-stack-empty">选择线程后查看当前调用栈。</div>
              )}
            </Card>
          </div>
        </div>
      )}
    </EditPageShell>
  );
}
