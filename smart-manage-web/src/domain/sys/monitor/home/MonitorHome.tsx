import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { Alert, Button, Card, Table, Tag } from 'antd';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { formatBeijingInstant } from '@/domain/common/component/beijingTime';
import { runtimeMonitorAccess } from '../runtime/permissions';
import { useMonitorNavigation } from '../common/useMonitorNavigation';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useQuery } from '@tanstack/react-query';
import { monitorOverviewApi } from './api';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import './monitorHome.css';
const healthColor = (status: string) =>
  status === 'UP' ? 'success' : status === 'UNKNOWN' ? 'default' : 'error';
const MonitorHome = ({ active }: { active: boolean }) => {
  const access = usePermissionAccess(runtimeMonitorAccess.prefix);
  const allowed = !access.loading && access.can(runtimeMonitorAccess.permissions.view);
  const navigate = useMonitorNavigation('monitor');
  const openAlert = navigate('monitor_alert', 'sys/monitor/alert');
  const openRuntime = navigate('runtime_monitor', 'sys/monitor/runtime');
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: ['sys-monitor-overview'],
    queryFn: monitorOverviewApi,
    enabled: active && allowed,
    refetchInterval: resourcePollInterval(active ? 10000 : false),
  });
  if (!allowed)
    return (
      <div className="sm-app-home sm-monitor-home">
        <QuickLaunchCard scope="APPLICATION" appNumber="monitor" />
        {access.error && (
          <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
        )}
      </div>
    );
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
      {query.isRefetchError && query.dataUpdatedAt > 0 && (
        <Alert
          type="warning"
          showIcon
          title={`刷新失败，当前显示 ${formatBeijingInstant(new Date(query.dataUpdatedAt))} 的上次结果`}
        />
      )}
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
          <div className="sm-app-home-metric-caption sm-monitor-home-observer">
            <div title={data?.observerInstanceId}>
              {data?.observerInstanceId ? `观测实例 ${data.observerInstanceId}` : '暂无健康采样'}
            </div>
            {data?.sampledAt && <div>{data.sampledAt}</div>}
          </div>
        </Card>
      </HomeCardGrid>
      <Card
        className="sm-app-home-card"
        title={data ? `当前异常 · 共 ${data.pendingCount + data.firingCount} 条` : '当前异常'}
        extra={
          openAlert && (
            <Button type="link" onClick={() => openAlert({ status: 'ACTIVE' })}>
              查看全部
            </Button>
          )
        }
      >
        <Table
          size="small"
          pagination={false}
          scroll={{ x: 840 }}
          rowKey="id"
          dataSource={data?.currentAbnormal ?? []}
          columns={[
            {
              ellipsis: true,
              title: '级别',
              dataIndex: 'severity',
              width: 100,
              render: (value: string) => (
                <Tag
                  color={value === 'CRITICAL' ? 'error' : value === 'WARNING' ? 'warning' : 'blue'}
                >
                  {value === 'CRITICAL' ? '严重' : value === 'WARNING' ? '警告' : '提示'}
                </Tag>
              ),
            },
            {
              ellipsis: true,
              title: '状态',
              dataIndex: 'status',
              width: 95,
              render: (status: string) => (status === 'FIRING' ? '告警中' : '待触发'),
            },
            { ellipsis: true, title: '开始时间', dataIndex: 'startedAt', width: 165 },
            {
              ellipsis: true,
              title: '规则',
              dataIndex: 'ruleName',
              width: 195,
              render: (name: string, item) =>
                openAlert ? (
                  <Button
                    size="small"
                    type="link"
                    title={name}
                    onClick={() => openAlert({ incidentId: item.id })}
                  >
                    {name}
                  </Button>
                ) : (
                  name
                ),
            },
            {
              ellipsis: true,
              title: '对象',
              render: (_, item) => {
                const label = `${item.scopeType === 'HOST' ? '主机' : item.scopeType === 'INSTANCE' ? '实例' : '数据库'} · ${item.scopeId}`;
                if (!openRuntime || item.scopeType === 'DATABASE') return label;
                return (
                  <Button
                    size="small"
                    type="link"
                    title={label}
                    onClick={() =>
                      openRuntime(
                        item.scopeType === 'HOST'
                          ? { hostId: item.scopeId }
                          : { instanceId: item.scopeId },
                      )
                    }
                  >
                    {label}
                  </Button>
                );
              },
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
            {
              ellipsis: true,
              title: '主机',
              dataIndex: 'hostName',
              render: (name: string, item) =>
                openRuntime ? (
                  <Button
                    size="small"
                    type="link"
                    title={name}
                    onClick={() => openRuntime({ hostId: item.hostId })}
                  >
                    {name}
                  </Button>
                ) : (
                  name
                ),
            },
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
