import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useLayoutEffect, useMemo, useRef, useState } from 'react';
import {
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
import { useIsMutating, useQuery, useQueryClient } from '@tanstack/react-query';
import type { PageComponentProps } from '@/domain/common/page/types';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { MonitorInstance } from '../runtime/types';
import { runtimeMonitorQueryKeys } from '../runtime/queryKeys';
import { useMonitorInstances } from '../runtime/useMonitorInstances';
import { slowSqlApi } from './api';
import { slowSqlAccess } from './permissions';
import { slowSqlQueryKeys } from './queryKeys';
import type { SlowSqlSnapshot, SlowSqlStat } from './types';
import './slowSqlMonitor.css';

const PAGE_SIZE = 20;

export default function SlowSqlMonitorPage(props: PageComponentProps) {
  return <SlowSqlDirectory key={props.context?.revision} {...props} />;
}

function SlowSqlDirectory({ active, context }: PageComponentProps) {
  const directory = useMonitorInstances(active, 'online', context);
  // 同名实例重启后重建进程内视图，旧选择、未提交输入与在途命令回调都不跨进程复用。
  return <SlowSqlMonitorInstance key={directory.startupId} directory={directory} active={active} />;
}

function SlowSqlMonitorInstance({
  directory,
  active,
}: {
  directory: ReturnType<typeof useMonitorInstances>;
  active: boolean;
}) {
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const [keyword, setKeyword] = useState('');
  const [thresholdInput, setThresholdInput] = useState<number>();
  const [pageNum, setPageNum] = useState(1);
  const { can } = usePermissionAccess(slowSqlAccess.prefix);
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
  // 全局确认框可能比原目标存活得久。目标一旦离线或重启，同名节点恢复也不能复用旧确认。
  const clearConfirmationValid = useRef(false);
  useLayoutEffect(() => {
    return () => {
      clearConfirmationValid.current = false;
    };
  }, []);
  const snapshotKey = slowSqlQueryKeys.snapshot(instanceId, startupId);
  const snapshotQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: snapshotKey,
    queryFn: () =>
      slowSqlApi
        .snapshot(instanceId!, startupId!)
        .catch((error) => handleTargetError(error, snapshotKey)),
    enabled: active && !error && Boolean(instanceId && startupId),
  });
  const snapshotError = directory.targetError ?? getBlockingQueryError(snapshotQuery);
  const retryQuery = directory.targetError ? instancesQuery : snapshotQuery;
  const updateSnapshot = async (snapshot: SlowSqlSnapshot) => {
    const queryKey = slowSqlQueryKeys.snapshot(snapshot.instanceId, startupId);
    // 命令执行期间重新激活页签可能触发读取，不能让迟到的旧统计覆盖命令返回的快照。
    await queryClient.cancelQueries({ queryKey, exact: true });
    queryClient.setQueryData(queryKey, snapshot);
    if (snapshot.instanceId === instanceId) {
      setThresholdInput(undefined);
      setPageNum(1);
    }
  };
  const thresholdMutation = useCommandMutation({
    mutationKey: snapshotKey,
    mutationFn: ({ targetId, threshold }: { targetId: string; threshold: number }) =>
      slowSqlApi.updateThreshold(targetId, threshold, startupId!).catch(handleTargetError),
    onSuccess: updateSnapshot,
    successMessage: '慢 SQL 阈值已更新',
  });
  const clearMutation = useCommandMutation({
    mutationKey: snapshotKey,
    mutationFn: (targetId: string) =>
      slowSqlApi.clear(targetId, startupId!).catch(handleTargetError),
    onSuccess: updateSnapshot,
    successMessage: 'SQL 统计已清空',
  });
  // 短暂离线后重选同一进程会重建组件，必须等之前的阈值调整和清空命令都完成。
  const busy = useIsMutating({ mutationKey: snapshotKey, exact: true }) > 0;
  const canConfigure = can(slowSqlAccess.permissions.config);
  const filteredRecords = useMemo(() => {
    const normalizedKeyword = keyword.trim().toLowerCase();
    return (snapshotQuery.data?.records ?? []).filter(
      (record) => !normalizedKeyword || record.sql.toLowerCase().includes(normalizedKeyword),
    );
  }, [keyword, snapshotQuery.data?.records]);
  const effectivePageNum = Math.min(
    pageNum,
    Math.max(1, Math.ceil(filteredRecords.length / PAGE_SIZE)),
  );

  return (
    <EditPageShell
      title="慢 SQL 分析"
      notice={
        instancesQuery.data && !directoryLoading && !instanceId
          ? {
              key: 'slow-sql-no-target',
              type: 'warning',
              title: '未选中在线实例，请重新选择。',
            }
          : !snapshotError && snapshotQuery.data
            ? {
                key: 'slow-sql-snapshot',
                title: `实例 ${snapshotQuery.data.instanceId} 的 Druid 内存聚合统计在重启或清空后丢失，阈值变化不追溯逐次执行记录。`,
              }
            : undefined
      }
      loading={directoryLoading || snapshotQuery.isLoading}
      error={error}
      onRetry={() => {
        if (instancesQuery.isEnabled) void instancesQuery.refetch({ cancelRefetch: false });
      }}
      actions={
        <Space size={10} wrap>
          <Select
            className="sm-slow-sql-instance"
            aria-label="在线实例"
            disabled={busy}
            value={instanceId}
            placeholder="选择在线实例"
            options={instances.map((item) => ({ value: item.instanceId, label: item.instanceId }))}
            onChange={selectInstance}
          />
          <Button
            type="primary"
            disabled={busy || !snapshotQuery.isEnabled}
            loading={snapshotQuery.isFetching}
            onClick={() => void snapshotQuery.refetch()}
          >
            立即刷新
          </Button>
          {can(slowSqlAccess.permissions.clear) && (
            <Button
              danger
              loading={clearMutation.isPending}
              disabled={
                !snapshotQuery.data ||
                !snapshotQuery.isEnabled ||
                busy ||
                snapshotQuery.isFetching ||
                Boolean(snapshotError)
              }
              onClick={() => {
                if (!instanceId) return;
                clearConfirmationValid.current = true;
                void confirmOperation({
                  type: 'destructive',
                  title: '清空实例 SQL 统计？',
                  description: `实例 ${instanceId} 的内存统计清空后不可恢复，不影响数据库数据。`,
                  confirmText: '确认清空',
                  onConfirm: async () => {
                    // 确认框独立于页面。已有轮询时等它返回，不用刷新前的缓存放行，也不取消轮询。
                    const key = runtimeMonitorQueryKeys.instances();
                    const before = queryClient.getQueryState(key);
                    if (before?.fetchStatus === 'fetching') {
                      await instancesQuery.refetch({ cancelRefetch: false });
                    }
                    const latest = queryClient.getQueryState<MonitorInstance[]>(key);
                    // 取消请求可能回滚到上一次成功的缓存，必须确认等待期间确有新结果。
                    if (
                      latest?.status !== 'success' ||
                      latest.fetchStatus !== 'idle' ||
                      (before?.fetchStatus === 'fetching' &&
                        latest.dataUpdateCount === before.dataUpdateCount)
                    ) {
                      feedback.warning('无法确认目标实例状态，未清空统计，请稍后重试。');
                      return;
                    }
                    const target = latest.data?.find((item) => item.instanceId === instanceId);
                    // 其他页签刚确认进程已重启时，目录和本页渲染可能还没更新。
                    if (
                      !clearConfirmationValid.current ||
                      queryClient.getQueryData(
                        runtimeMonitorQueryKeys.startupConflict(instanceId, startupId),
                      ) ||
                      !target?.online ||
                      target.startupId !== startupId ||
                      target.lifecycle === 'RETIRED'
                    ) {
                      feedback.warning('目标实例已不可用，未清空统计，请重新选择。');
                      return;
                    }
                    return clearMutation.mutateAsync(instanceId);
                  },
                });
              }}
            >
              清空统计
            </Button>
          )}
        </Space>
      }
    >
      {snapshotError ? (
        <RequestErrorState
          error={snapshotError}
          onRetry={() => {
            if (retryQuery.isEnabled) void retryQuery.refetch({ cancelRefetch: false });
          }}
        />
      ) : (
        instanceId &&
        snapshotQuery.data && (
          <div className="sm-slow-sql-monitor">
            <div className="sm-slow-sql-summary">
              {canConfigure && (
                <Form
                  layout="vertical"
                  variant="underlined"
                  className="sm-edit-form sm-slow-sql-settings"
                >
                  <FormFieldGrid maxColumns={1}>
                    <FormFieldCell>
                      <Form.Item
                        className="sm-edit-field-content"
                        label="慢 SQL 阈值"
                        htmlFor="slow-sql-threshold"
                      >
                        <InputNumber
                          id="slow-sql-threshold"
                          className="sm-edit-control-full"
                          suffix="ms"
                          value={thresholdInput ?? snapshotQuery.data.thresholdMs}
                          min={100}
                          max={60000}
                          precision={0}
                          disabled={busy}
                          onChange={(value) => setThresholdInput(value ?? undefined)}
                        />
                      </Form.Item>
                    </FormFieldCell>
                  </FormFieldGrid>
                  <Button
                    type="primary"
                    loading={thresholdMutation.isPending}
                    disabled={
                      busy ||
                      snapshotQuery.isFetching ||
                      thresholdInput === undefined ||
                      thresholdInput === snapshotQuery.data.thresholdMs
                    }
                    onClick={() =>
                      thresholdInput !== undefined &&
                      thresholdMutation.mutate({ targetId: instanceId, threshold: thresholdInput })
                    }
                  >
                    应用阈值
                  </Button>
                </Form>
              )}
              <Space wrap size={16}>
                <Typography.Text>当前阈值 {snapshotQuery.data.thresholdMs} ms</Typography.Text>
                <Typography.Text type="secondary">
                  采样时间 {snapshotQuery.data.sampleTime}
                </Typography.Text>
              </Space>
            </div>
            <Card
              className="sm-slow-sql-card"
              title={
                <Space size={10} wrap>
                  <Typography.Text strong>慢 SQL 列表</Typography.Text>
                  <Tag>{filteredRecords.length} 条</Tag>
                  <Input
                    className="sm-slow-sql-search"
                    allowClear
                    placeholder="按 SQL 关键字筛选"
                    value={keyword}
                    onChange={(event) => {
                      setKeyword(event.target.value);
                      setPageNum(1);
                    }}
                  />
                </Space>
              }
              extra={
                <Pagination
                  size="small"
                  showQuickJumper
                  showLessItems
                  current={effectivePageNum}
                  pageSize={PAGE_SIZE}
                  total={filteredRecords.length}
                  showSizeChanger={false}
                  onChange={setPageNum}
                />
              }
            >
              <Table<SlowSqlStat>
                className="sm-slow-sql-table"
                size="small"
                // Table 先对全部匹配记录排序再切页，分页控件仍放在卡片标题栏。
                pagination={{ current: effectivePageNum, pageSize: PAGE_SIZE, placement: ['none'] }}
                rowKey="id"
                dataSource={filteredRecords}
                onChange={() => setPageNum(1)}
                sticky
                scroll={{ x: 1900, y: 1 }}
                expandable={{
                  expandedRowRender: (record) => (
                    <Typography.Paragraph className="sm-slow-sql-full-text" copyable>
                      {record.sql}
                    </Typography.Paragraph>
                  ),
                }}
                columns={[
                  { title: 'SQL 模板', dataIndex: 'sql', ellipsis: true },
                  {
                    ellipsis: true,
                    title: '总耗时（ms）',
                    dataIndex: 'executeMillisTotal',
                    width: 140,
                    sorter: (left, right) => left.executeMillisTotal - right.executeMillisTotal,
                  },
                  {
                    ellipsis: true,
                    title: '最大耗时（ms）',
                    dataIndex: 'executeMillisMax',
                    width: 150,
                    sorter: (left, right) => left.executeMillisMax - right.executeMillisMax,
                  },
                  {
                    ellipsis: true,
                    title: '平均耗时（ms）',
                    dataIndex: 'executeMillisAverage',
                    width: 150,
                    render: (value: number) => value.toFixed(2),
                    sorter: (left, right) => left.executeMillisAverage - right.executeMillisAverage,
                  },
                  {
                    ellipsis: true,
                    title: '执行次数',
                    dataIndex: 'executeCount',
                    width: 110,
                    sorter: (left, right) => left.executeCount - right.executeCount,
                  },
                  {
                    ellipsis: true,
                    title: '成功次数',
                    dataIndex: 'executeSuccessCount',
                    width: 110,
                    sorter: (left, right) => left.executeSuccessCount - right.executeSuccessCount,
                  },
                  {
                    ellipsis: true,
                    title: '错误次数',
                    dataIndex: 'errorCount',
                    width: 110,
                    sorter: (left, right) => left.errorCount - right.errorCount,
                  },
                  { ellipsis: true, title: '最大并发', dataIndex: 'concurrentMax', width: 110 },
                  {
                    ellipsis: true,
                    title: '事务内次数',
                    dataIndex: 'inTransactionCount',
                    width: 120,
                  },
                  { ellipsis: true, title: '读取行数', dataIndex: 'fetchRowCount', width: 120 },
                  { ellipsis: true, title: '更新行数', dataIndex: 'updateCount', width: 120 },
                  {
                    ellipsis: true,
                    title: '最近执行时间',
                    dataIndex: 'lastExecuteTime',
                    width: 150,
                  },
                ]}
              />
            </Card>
          </div>
        )
      )}
    </EditPageShell>
  );
}
