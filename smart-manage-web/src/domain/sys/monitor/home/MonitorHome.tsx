import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { Card, Table, Tag } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useQuery } from '@tanstack/react-query';
import { monitorOverviewApi } from './api';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import './monitorHome.css';
const healthColor = (status: string) =>
  status === 'UP' ? 'success' : status === 'UNKNOWN' ? 'default' : 'error';
const MonitorHome = ({ active }: { active: boolean }) => {
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: ['sys-monitor-overview'],
    queryFn: monitorOverviewApi,
    enabled: active,
    refetchInterval: resourcePollInterval(active ? 10000 : false),
  });
  if (getBlockingQueryError(query))
    return (
      <div className="sm-app-home sm-monitor-home">
        <QuickLaunchCard scope="APPLICATION" appNumber="monitor" />
        <RequestErrorState
          title="运维总览加载失败"
          error={query.error}
          onRetry={() => {
            if (query.isEnabled) void query.refetch();
          }}
        />
      </div>
    );
  const data = query.data;
  return (
    <div className="sm-app-home sm-monitor-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="monitor" />
      <HomeCardGrid className="sm-monitor-home-metrics">
        <Card className="sm-app-home-card" loading={query.isLoading}>
          <div className="sm-app-home-metric-title">主机遥测</div>
          <div className="sm-monitor-home-ratio">
            <strong>{data?.hostTelemetryAvailable ?? 0}</strong>
            <span>/ {data?.hostTotal ?? 0}</span>
          </div>
          <div className="sm-app-home-metric-caption">可用 / 总数</div>
        </Card>
        <Card className="sm-app-home-card" loading={query.isLoading}>
          <div className="sm-app-home-metric-title">应用实例</div>
          <div className="sm-monitor-home-ratio">
            <strong>{data?.applicationOnline ?? 0}</strong>
            <span>/ {data?.applicationTotal ?? 0}</span>
          </div>
          <div className="sm-app-home-metric-caption">在线 / 总数</div>
        </Card>
        <Card className="sm-app-home-card" loading={query.isLoading}>
          <div className="sm-app-home-metric-title">告警状态</div>
          <div className="sm-monitor-home-alerts">
            <div>
              <strong>{data?.pendingCount ?? 0}</strong>
              <span>待触发</span>
            </div>
            <div>
              <strong>{data?.firingCount ?? 0}</strong>
              <span>告警中</span>
            </div>
            <div className="sm-monitor-home-alert--critical">
              <strong>{data?.criticalCount ?? 0}</strong>
              <span>严重</span>
            </div>
          </div>
        </Card>
        <Card className="sm-app-home-card" loading={query.isLoading}>
          <div className="sm-app-home-metric-title">基础设施</div>
          <div className="sm-monitor-home-infrastructure">
            <Tag color={healthColor(data?.databaseHealth ?? 'UNKNOWN')}>
              DB {data?.databaseHealth ?? 'UNKNOWN'}
            </Tag>
            <Tag color={healthColor(data?.redisHealth ?? 'UNKNOWN')}>
              Redis {data?.redisHealth ?? 'UNKNOWN'}
            </Tag>
          </div>
        </Card>
      </HomeCardGrid>
      <Card className="sm-app-home-card" title="当前异常">
        <Table
          size="small"
          pagination={false}
          scroll={{ x: 840 }}
          rowKey={(item) => `${item.ruleCode}:${item.scopeType}:${item.scopeId}`}
          dataSource={data?.currentAbnormal ?? []}
          columns={[
            {
              ellipsis: true,
              title: '级别',
              dataIndex: 'severity',
              width: 100,
              render: (value: string) => (
                <Tag color={value === 'CRITICAL' ? 'error' : 'warning'}>{value}</Tag>
              ),
            },
            { ellipsis: true, title: '规则', dataIndex: 'ruleCode', width: 220 },
            {
              ellipsis: true,
              title: '对象',
              render: (_, item) => `${item.scopeType} · ${item.scopeId}`,
              width: 240,
            },
            { ellipsis: true, title: '摘要', dataIndex: 'summary' },
          ]}
        />
      </Card>
      <Card className="sm-app-home-card" title="拓扑摘要">
        <Table
          size="small"
          pagination={false}
          scroll={{ x: 840 }}
          rowKey="hostId"
          dataSource={data?.topology ?? []}
          columns={[
            { ellipsis: true, title: '主机', dataIndex: 'hostName' },
            { ellipsis: true, title: 'Host ID', dataIndex: 'hostId', width: 220 },
            {
              ellipsis: true,
              title: '遥测',
              dataIndex: 'telemetryStatus',
              width: 160,
              render: (value: string) => (
                <Tag color={value === 'UP' ? 'success' : 'warning'}>
                  {value === 'UP' ? '可用' : '不可用'}
                </Tag>
              ),
            },
            {
              ellipsis: true,
              title: '实例在线 / 总数',
              width: 150,
              render: (_, item) => `${item.onlineInstances} / ${item.totalInstances}`,
            },
          ]}
        />
      </Card>
    </div>
  );
};

export default MonitorHome;
