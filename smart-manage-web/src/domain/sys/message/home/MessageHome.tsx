import { useMemo } from 'react';
import { Button, Card } from 'antd';
import { useQuery } from '@tanstack/react-query';
import type { EChartsCoreOption } from 'echarts/core';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import SmChart from '@/domain/common/chart/SmChart';
import { chartTaskStatusColors } from '@/domain/common/chart/chartColors';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { recordAccess } from '../email/permissions';
import { emailRecordQueryKeys } from '../email/queryKeys';
import { inboxBroadcastAccess } from '../inbox/permissions';
import { inboxAdminQueryKeys } from '../inbox/queryKeys';
import { messageHomeApi, type EmailTrend } from './api';
import { useMessageNavigation } from './useMessageNavigation';
import './MessageHome.css';

type Locate = (params: Record<string, string>) => boolean;
type Metric = { label: string; value: number; params: Record<string, string>; danger?: boolean };

function Metrics({ items, locate }: { items: Metric[]; locate?: Locate }) {
  return (
    <div className="sm-message-metrics">
      {items.map(({ label, value, params, danger }) => {
        const content = (
          <>
            <strong>{Number(value).toLocaleString()}</strong>
            <span>{label}</span>
          </>
        );
        return (
          <div key={label}>
            {locate ? (
              <Button
                type="link"
                danger={danger && Number(value) > 0}
                onClick={() => locate(params)}
              >
                {content}
              </Button>
            ) : (
              content
            )}
          </div>
        );
      })}
    </div>
  );
}

function MailTrend({ trends, locate }: { trends: EmailTrend[]; locate?: Locate }) {
  const option = useMemo<EChartsCoreOption>(
    () => ({
      tooltip: { trigger: 'axis' },
      legend: { bottom: 0 },
      grid: {
        left: 50,
        right: 18,
        top: 16,
        bottom: 50,
        // 轴标签占用网格内空间，底部留给图例。
        outerBoundsMode: 'same',
        outerBoundsContain: 'axisLabel',
      },
      xAxis: { type: 'category', data: trends.map((day) => day.date.slice(5)) },
      yAxis: { type: 'value', minInterval: 1 },
      series: [
        {
          name: 'SMTP 已接受',
          type: 'bar',
          itemStyle: { color: chartTaskStatusColors.success },
          data: trends.map((day) => Number(day.accepted)),
        },
        {
          name: '最终失败',
          type: 'bar',
          itemStyle: { color: chartTaskStatusColors.failed },
          data: trends.map((day) => Number(day.failed)),
        },
      ],
    }),
    [trends],
  );
  return (
    <HomeCardGrid>
      <Card title="近七日邮件投递趋势" className="sm-app-home-card sm-home-card-span-3">
        <div className="sm-message-home-chart">
          <SmChart
            option={option}
            ariaLabel="近七日按完成日期统计的 SMTP 已接受与最终失败邮件任务数"
          />
        </div>
      </Card>
      <Card title="每日任务数" className="sm-app-home-card sm-home-card-span-1">
        <table className="sm-message-days">
          <thead>
            <tr>
              <th>日期</th>
              <th>已接受</th>
              <th>失败</th>
            </tr>
          </thead>
          <tbody>
            {[...trends].reverse().map((day) => (
              <tr key={day.date}>
                <th scope="row">{day.date.slice(5)}</th>
                {(['SUCCESS', 'FAILED'] as const).map((status) => {
                  const count = status === 'SUCCESS' ? day.accepted : day.failed;
                  return (
                    <td key={status}>
                      {locate ? (
                        <Button
                          size="small"
                          type="link"
                          onClick={() => locate({ status, begin: day.date, end: day.date })}
                        >
                          {count}
                        </Button>
                      ) : (
                        count
                      )}
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </HomeCardGrid>
  );
}

const waitLabel = (seconds: number) =>
  seconds < 60
    ? seconds + ' 秒'
    : seconds < 3600
      ? Math.floor(seconds / 60) + ' 分钟'
      : Math.floor(seconds / 3600) + ' 小时 ' + Math.floor((seconds % 3600) / 60) + ' 分钟';

function MailCards({ active, locate }: { active: boolean; locate?: Locate }) {
  const access = usePermissionAccess(recordAccess.prefix);
  const allowed = !access.loading && access.can(recordAccess.permissions.listPage);
  const query = useQuery({
    queryKey: [...emailRecordQueryKeys.lists(), 'overview'],
    queryFn: messageHomeApi.email,
    enabled: active && allowed,
    meta: { errorPresentation: 'local-initial' },
  });
  if (access.error)
    return <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />;
  if (!allowed) return null;
  if (query.error)
    return (
      <RequestErrorState
        title="邮件统计加载失败"
        error={query.error}
        onRetry={() => void query.refetch()}
      />
    );
  const data = query.data;
  if (!data) return <Card className="sm-app-home-card" loading />;
  const period = { begin: data.trends[0]!.date, end: data.today };
  const total = (field: 'failed' | 'unknown') =>
    data.trends.reduce((sum, day) => sum + Number(day[field]), 0);
  return (
    <>
      <HomeCardGrid>
        <Card
          className="sm-app-home-card sm-home-card-span-2"
          title="邮件队列"
          extra={
            <Button size="small" loading={query.isFetching} onClick={() => void query.refetch()}>
              刷新邮件
            </Button>
          }
        >
          <Metrics
            locate={locate}
            items={[
              { label: '待发送', value: data.pending, params: { status: 'PENDING' } },
              { label: '等待重试', value: data.retryWait, params: { status: 'RETRY_WAIT' } },
            ]}
          />
          <div className="sm-app-home-metric-caption">
            已到发送时间的任务最长等待 {waitLabel(Number(data.oldestWaitSeconds))}
          </div>
        </Card>
        <Card className="sm-app-home-card sm-home-card-span-2" title="近七日邮件异常">
          <Metrics
            locate={locate}
            items={[
              {
                label: '最终失败',
                value: total('failed'),
                params: { status: 'FAILED', ...period },
                danger: true,
              },
              {
                label: '结果未知',
                value: total('unknown'),
                params: { status: 'UNKNOWN', ...period },
                danger: true,
              },
            ]}
          />
          <div className="sm-app-home-metric-caption">
            按任务完成时间统计，结果未知的邮件可能已被接收
          </div>
        </Card>
      </HomeCardGrid>
      <MailTrend trends={data.trends} locate={locate} />
    </>
  );
}

function BroadcastCard({ active, locate }: { active: boolean; locate?: Locate }) {
  const access = usePermissionAccess(inboxBroadcastAccess.prefix);
  const allowed = !access.loading && access.can(inboxBroadcastAccess.permissions.listPage);
  const query = useQuery({
    queryKey: [...inboxAdminQueryKeys.lists(), 'overview'],
    queryFn: messageHomeApi.broadcast,
    enabled: active && allowed,
    meta: { errorPresentation: 'local-initial' },
  });
  if (access.error)
    return <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />;
  if (!allowed) return null;
  if (query.error)
    return (
      <RequestErrorState
        title="公告统计加载失败"
        error={query.error}
        onRetry={() => void query.refetch()}
      />
    );
  const data = query.data;
  return (
    <HomeCardGrid>
      <Card
        className="sm-app-home-card sm-home-card-span-4"
        title="全站公告"
        loading={!data}
        extra={
          <Button size="small" loading={query.isFetching} onClick={() => void query.refetch()}>
            刷新公告
          </Button>
        }
      >
        {data && (
          <Metrics
            locate={locate}
            items={[
              {
                label: '待发布及发布中',
                value: data.pending,
                params: { status: 'PENDING,PUBLISHING' },
              },
              { label: '发布失败', value: data.failed, params: { status: 'FAILED' }, danger: true },
              {
                label: '今日已发布',
                value: data.published,
                params: { status: 'PUBLISHED', publishDate: data.today },
              },
            ]}
          />
        )}
      </Card>
    </HomeCardGrid>
  );
}

export default function MessageHome({ active }: { active: boolean }) {
  const administrator = useUserStore(selectIsAdministrator);
  const navigate = useMessageNavigation();
  return (
    <div className="sm-app-home sm-message-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="message" />
      <BroadcastCard active={active} locate={navigate('inbox_broadcast')} />
      {administrator && <MailCards active={active} locate={navigate('email_record')} />}
    </div>
  );
}
