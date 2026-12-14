import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { useState } from 'react';
import { Button, Card, Input, Progress, Space, Statistic, Switch, Table, Tag, Tooltip } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQuery } from '@tanstack/react-query';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import type { PageComponentProps } from '@/domain/common/page/types';
import { cacheApi } from './api';
import { cacheQueryKeys } from './queryKeys';
import type { ManagedCache } from './types';
import './cachePage.css';

function formatBytes(bytes: number) {
  if (bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  const unitIndex = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
  return `${(bytes / 1024 ** unitIndex).toFixed(unitIndex === 0 ? 0 : 2)} ${units[unitIndex]}`;
}

function formatRate(rate?: number) {
  return rate === undefined ? '-' : `${(rate * 100).toFixed(1)}%`;
}

const cacheStates = {
  NOT_CREATED: { color: 'default', label: '尚未创建' },
  UNAVAILABLE: { color: 'warning', label: '统计不可用' },
  IDLE: { color: 'processing', label: '本周期无访问' },
  ACTIVE: { color: 'success', label: '本周期有访问' },
} as const;

export default function CachePage({ active }: PageComponentProps) {
  const [autoRefresh, setAutoRefresh] = useState(true);
  const [keyword, setKeyword] = useState('');
  const refetchInterval = resourcePollInterval(active && autoRefresh ? 10_000 : false);
  const cacheQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: cacheQueryKeys.overview(),
    queryFn: cacheApi.overview,
    enabled: active,
    refetchInterval,
  });
  const runtimeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: cacheQueryKeys.runtime(),
    queryFn: cacheApi.runtime,
    enabled: active,
    refetchInterval,
  });
  const caches = cacheQuery.data?.caches ?? [];
  // 列表筛选只作用于已登记项，概览始终按当前节点的完整统计周期汇总。
  const search = keyword.trim().toLowerCase();
  const filteredCaches = search
    ? caches.filter((item) =>
        [item.displayName, item.name, item.description].some((value) =>
          value?.toLowerCase().includes(search),
        ),
      )
    : caches;
  const totalReads = caches.reduce((total, cache) => total + cache.getCount, 0);
  const totalHits = caches.reduce((total, cache) => total + cache.hitCount, 0);
  const totalMisses = caches.reduce((total, cache) => total + cache.missCount, 0);
  const jetCacheHitRate = totalReads > 0 ? totalHits / totalReads : undefined;
  const activeCount = caches.filter((cache) => cache.state === 'ACTIVE').length;
  const createdCount = caches.filter((cache) => cache.state !== 'NOT_CREATED').length;
  const maximumMemory = runtimeQuery.data?.maxMemoryBytes ?? 0;
  const usedMemory = runtimeQuery.data?.usedMemoryBytes ?? 0;
  const memoryPercentage =
    maximumMemory > 0 ? Math.min((usedMemory / maximumMemory) * 100, 100) : undefined;
  const statStartedAt = caches.find((cache) => cache.statStartedAt)?.statStartedAt;

  const columns: ColumnsType<ManagedCache> = [
    {
      ellipsis: true,
      title: '已登记缓存',
      dataIndex: 'displayName',
      minWidth: 210,
      render: (value, record) => (
        <div className="sm-cache-name-cell">
          <strong>{value}</strong>
          <span>{record.description}</span>
          <code>{record.name}</code>
        </div>
      ),
    },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'state',
      filters: Object.entries(cacheStates).map(([value, state]) => ({ text: state.label, value })),
      onFilter: (value, cache) => cache.state === value,
      width: 150,
      render: (value: ManagedCache['state']) => {
        const state = cacheStates[value];
        return <Tag color={state.color}>{state.label}</Tag>;
      },
    },
    {
      ellipsis: true,
      title: '策略',
      filters: [
        { text: 'LOCAL', value: 'LOCAL' },
        { text: 'REMOTE', value: 'REMOTE' },
      ],
      onFilter: (value, cache) => cache.type === value,
      width: 120,
      render: (_, record) => (
        <div className="sm-cache-compact-cell">
          <span>{record.type}</span>
          <small>TTL {record.expireSeconds} 秒</small>
        </div>
      ),
    },
    {
      ellipsis: true,
      title: '本周期读取',
      dataIndex: 'getCount',
      sorter: (left, right) => left.getCount - right.getCount,
      width: 150,
      render: (value: number, record) => (
        <div className="sm-cache-compact-cell">
          <strong>{value}</strong>
          <small>
            命中 {record.hitCount} · 未命中 {record.missCount}
          </small>
        </div>
      ),
    },
    {
      ellipsis: true,
      title: '命中率',
      dataIndex: 'hitRate',
      width: 150,
      render: (value: number, record) =>
        record.getCount > 0 ? (
          <Progress percent={value * 100} size="small" format={() => formatRate(value)} />
        ) : (
          <span className="sm-cache-muted">-</span>
        ),
    },
    {
      ellipsis: true,
      title: '性能',
      width: 140,
      render: (_, record) => (
        <div className="sm-cache-compact-cell">
          <span>{record.qps.toFixed(2)} QPS</span>
          <small>{record.averageGetTime.toFixed(2)} ms 平均</small>
        </div>
      ),
    },
    {
      ellipsis: true,
      title: '失败',
      dataIndex: 'failCount',
      sorter: (left, right) => left.failCount - right.failCount,
      width: 90,
      render: (value: number) => (
        <span className={value > 0 ? 'sm-cache-danger' : undefined}>{value}</span>
      ),
    },
  ];

  const error = getBlockingQueryError(cacheQuery) ?? getBlockingQueryError(runtimeQuery);
  const refresh = () => {
    if (!active) return;
    void cacheQuery.refetch();
    void runtimeQuery.refetch();
  };
  return (
    <EditPageShell
      title="缓存状态"
      loading={false}
      error={error}
      onRetry={refresh}
      actions={
        <Space>
          <span>每 10 秒刷新</span>
          <Switch aria-label="每 10 秒刷新" checked={autoRefresh} onChange={setAutoRefresh} />
          <Button
            type="primary"
            loading={cacheQuery.isFetching || runtimeQuery.isFetching}
            onClick={refresh}
          >
            刷新
          </Button>
        </Space>
      }
    >
      <div className="sm-cache-page">
        <Card
          size="small"
          classNames={{ body: 'sm-cache-overview' }}
          loading={runtimeQuery.isLoading || cacheQuery.isLoading}
        >
          <section className="sm-cache-overview-section">
            <div className="sm-cache-section-heading">
              <strong>Redis</strong>
              <Tag color={runtimeQuery.data?.available ? 'success' : 'error'}>
                {runtimeQuery.data?.available ? '运行正常' : '不可用'}
              </Tag>
              <span>
                DB {runtimeQuery.data?.database ?? '-'} · Redis {runtimeQuery.data?.version ?? '-'}
              </span>
            </div>
            <div className="sm-cache-kpis">
              <Statistic title="Key 数" value={runtimeQuery.data?.dbSize ?? '-'} />
              <Statistic title="客户端" value={runtimeQuery.data?.connectedClients ?? '-'} />
              <Statistic title="累计命中率" value={formatRate(runtimeQuery.data?.hitRate)} />
            </div>
            <div className="sm-cache-memory-line">
              <span>内存</span>
              {memoryPercentage !== undefined ? (
                <Progress
                  percent={memoryPercentage}
                  size="small"
                  format={() =>
                    `${runtimeQuery.data?.usedMemoryDisplay ?? '-'} / ${formatBytes(maximumMemory)}`
                  }
                />
              ) : (
                <span>
                  {runtimeQuery.data?.available
                    ? `${runtimeQuery.data.usedMemoryDisplay} · 未设置 maxmemory`
                    : '-'}
                </span>
              )}
            </div>
          </section>
          <section className="sm-cache-overview-section">
            <div className="sm-cache-section-heading">
              <strong>JetCache 当前周期</strong>
              <Tag>{cacheQuery.data?.instanceId ?? '-'}</Tag>
              <Tooltip title="以下缓存来自后端统一缓存目录，不是根据当前 Redis Key 临时推断。未创建的登记缓存也会保留显示。">
                <span className="sm-cache-help">已登记 {caches.length} 项</span>
              </Tooltip>
            </div>
            <div className="sm-cache-kpis sm-cache-kpis-four">
              <Statistic title="读取" value={totalReads} />
              <Statistic title="命中率" value={formatRate(jetCacheHitRate)} />
              <Statistic title="活跃" value={activeCount} suffix={`/ ${createdCount}`} />
              <Statistic title="未命中" value={totalMisses} />
            </div>
            <div className="sm-cache-period-note">
              {statStartedAt
                ? `周期开始：${statStartedAt}`
                : '业务尚未使用缓存时，不会为了监控而创建实例。'}
              <span>统计按周期重置，仅代表当前节点。</span>
            </div>
          </section>
        </Card>
        <Card
          size="small"
          className="sm-cache-table-card"
          title="已登记 JetCache"
          extra={
            <Input
              allowClear
              aria-label="筛选已登记缓存"
              placeholder="搜索缓存名称、编码或说明"
              value={keyword}
              onChange={(event) => setKeyword(event.target.value)}
            />
          }
          loading={cacheQuery.isLoading}
        >
          <Table
            rowKey="name"
            columns={columns}
            dataSource={filteredCaches}
            pagination={false}
            size="small"
            scroll={{ x: 1000 }}
          />
        </Card>
      </div>
    </EditPageShell>
  );
}
