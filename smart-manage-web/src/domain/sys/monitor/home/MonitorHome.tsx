import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { Alert, Button, Card, Table, Tag } from 'antd';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { formatBeijingInstant } from '@/domain/common/component/beijingTime';
import { scopeLabels, severityColor, severityLabels, statusLabels } from '../alert/labels';
import { runtimeMonitorAccess } from '../runtime/permissions';
import { useMenuNavigation } from '@/pages/workbench/useMenuNavigation';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { monitorOverviewApi } from './api';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import HomeRatio from '@/domain/common/home/HomeRatio';
import './monitorHome.css';

function HealthTag({ name, status }: { name: string; status: string }) {
  if (status === 'UP') return <Tag color="success">{name} 正常</Tag>;
  if (status === 'UNKNOWN') return <Tag>{name} 未知</Tag>;
  return (
    <Tag color="error">
      {name} {status}
    </Tag>
  );
}

const MonitorHome = ({ active }: { active: boolean }) => {
  const access = usePermissionAccess(runtimeMonitorAccess.prefix);
  const allowed = !access.loading && access.can(runtimeMonitorAccess.permissions.view);
  const navigate = useMenuNavigation('monitor');
  const openAlert = navigate('monitor_alert', 'sys/monitor/alert');
  const openRuntime = navigate('runtime_monitor', 'sys/monitor/runtime');
  const query = useHomeQuery({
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
  let abnormalTitle = '当前异常';
  if (data) {
    const total = data.pendingCount + data.firingCount;
    abnormalTitle += ` · 共 ${total} 条`;
    if (total > data.currentAbnormal.length)
      abnormalTitle += `（展示前 ${data.currentAbnormal.length} 条）`;
  }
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
      <HomeCardGrid>
        <Card
          className="sm-app-home-card sm-home-card-span-2"
          title={
            <HomeCardTitle
              refreshLabel="刷新运维总览"
              refreshing={query.isFetching}
              onRefresh={() => {
                if (query.isEnabled) void query.refetch();
              }}
            >
              资源可用性
            </HomeCardTitle>
          }
          loading={!data}
        >
          {data && (
            <HomeMetrics
              items={[
                {
                  label: `主机遥测可用 ${data.hostTelemetryAvailable} / ${data.hostTotal}`,
                  value: (
                    <HomeRatio
                      label="主机遥测可用率"
                      count={data.hostTelemetryAvailable}
                      total={data.hostTotal}
                    />
                  ),
                },
                {
                  label: `实例在线 ${data.applicationOnline} / ${data.applicationTotal}`,
                  value: (
                    <HomeRatio
                      label="实例在线率"
                      count={data.applicationOnline}
                      total={data.applicationTotal}
                    />
                  ),
                },
              ]}
            />
          )}
        </Card>
        <Card
          className="sm-app-home-card sm-home-card-span-2"
          title="当前告警"
          loading={!data}
          extra={
            openAlert && (
              <Button type="link" size="small" onClick={() => openAlert({ status: 'ACTIVE' })}>
                查看全部
              </Button>
            )
          }
        >
          {data && (
            <>
              <HomeMetrics
                items={[
                  { label: '待触发', value: data.pendingCount, status: 'warning' },
                  { label: '告警中', value: data.firingCount, status: 'error' },
                ]}
              />
              <div className="sm-app-home-metric-caption">
                告警中有 {data.criticalCount} 条严重告警
              </div>
            </>
          )}
        </Card>
      </HomeCardGrid>
      <Card className="sm-app-home-card" title={abnormalTitle} loading={!data}>
        <Table
          size="small"
          pagination={false}
          locale={{ emptyText: '暂无异常' }}
          rowKey="id"
          dataSource={data?.currentAbnormal ?? []}
          columns={[
            {
              ellipsis: true,
              title: '级别与状态',
              dataIndex: 'severity',
              width: 122,
              render: (value: string, item) => (
                <>
                  <Tag color={severityColor[value]}>{severityLabels[value]}</Tag>
                  {statusLabels[item.status]}
                </>
              ),
            },
            {
              ellipsis: true,
              title: '规则',
              dataIndex: 'ruleName',
              width: 150,
              render: (name: string, item) =>
                openAlert ? (
                  <Button
                    size="small"
                    type="link"
                    className="sm-monitor-home-link"
                    classNames={{ content: 'sm-monitor-home-ellipsis' }}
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
                const label = `${scopeLabels[item.scopeType]} · ${item.scopeId}`;
                if (!openRuntime || item.scopeType === 'DATABASE') return label;
                return (
                  <Button
                    size="small"
                    type="link"
                    className="sm-monitor-home-link"
                    classNames={{ content: 'sm-monitor-home-ellipsis' }}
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
              width: 160,
            },
            { ellipsis: true, title: '摘要', dataIndex: 'summary' },
            { ellipsis: true, title: '开始时间', dataIndex: 'startedAt', width: 146 },
          ]}
        />
      </Card>
      <Card
        className="sm-app-home-card"
        title="拓扑摘要"
        loading={!data}
        extra={
          data && (
            <div className="sm-monitor-home-observer">
              <span title={data.observerInstanceId} className="sm-monitor-home-ellipsis">
                {data.observerInstanceId ? `观测实例 ${data.observerInstanceId}` : '暂无健康采样'}
              </span>
              {data.sampledAt && <span>采样 {data.sampledAt}</span>}
              <HealthTag name="DB" status={data.databaseHealth} />
              <HealthTag name="Redis" status={data.redisHealth} />
            </div>
          )
        }
      >
        <Table
          size="small"
          pagination={false}
          locale={{ emptyText: '暂无主机' }}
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
                    className="sm-monitor-home-link"
                    classNames={{ content: 'sm-monitor-home-ellipsis' }}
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
