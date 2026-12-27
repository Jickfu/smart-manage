import { useMemo, useState } from 'react';
import { Button, Card, Flex, Segmented, Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import type { EChartsCoreOption } from 'echarts/core';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import SmChart from '@/domain/common/chart/SmChart';
import { chartTaskStatusColors } from '@/domain/common/chart/chartColors';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { formatBeijingInstant } from '@/domain/common/component/beijingTime';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { recordAccess } from '../email/permissions';
import { emailRecordQueryKeys } from '../email/queryKeys';
import { inboxBroadcastAccess } from '../inbox/permissions';
import { inboxAdminQueryKeys } from '../inbox/queryKeys';
import { messageHomeApi, type EmailTrend } from './api';
import { useMessageNavigation } from './useMessageNavigation';

type Locate = (params: Record<string, string>) => boolean;

// 只有当前菜单可用时才把数字显示为可点击的入口。
const recordLink = (locate: Locate | undefined, params: Record<string, string>) =>
  locate && (() => locate(params));

// 图例、按日任务数和发送记录筛选共用同一组结果，未知不等同于最终失败。
const results = [
  {
    field: 'accepted',
    label: 'SMTP 已接受',
    status: 'SUCCESS',
    color: chartTaskStatusColors.success,
  },
  { field: 'failed', label: '最终失败', status: 'FAILED', color: chartTaskStatusColors.failed },
  { field: 'unknown', label: '结果未知', status: 'UNKNOWN', color: chartTaskStatusColors.unknown },
] as const;

function MailTrend({
  trends,
  today,
  locate,
}: {
  trends: EmailTrend[];
  today: string;
  locate?: Locate;
}) {
  const [view, setView] = useState('趋势图');
  const option = useMemo<EChartsCoreOption>(
    () => ({
      tooltip: { trigger: 'axis' },
      legend: { bottom: 0 },
      grid: {
        left: 50,
        right: 18,
        top: 16,
        bottom: 50,
        outerBoundsMode: 'same',
        outerBoundsContain: 'axisLabel',
      },
      xAxis: { type: 'category', data: trends.map((day) => day.date.slice(5)) },
      yAxis: { type: 'value', minInterval: 1 },
      series: results.map(({ field, label, color }) => ({
        name: label,
        type: 'bar' as const,
        itemStyle: { color },
        data: trends.map((day) => Number(day[field])),
      })),
    }),
    [trends],
  );
  const columns: ColumnsType<EmailTrend> = [
    { title: '完成日期', dataIndex: 'date', width: 160, ellipsis: true },
    ...results.map(({ field, label, status }) => ({
      title: label + '（个）',
      dataIndex: field,
      align: 'right' as const,
      // 每日任务数须完整显示，授权用户可以核对相应记录。
      ellipsis: false,
      render: (count: number, day: EmailTrend) =>
        locate ? (
          <Button
            type="link"
            size="small"
            aria-label={`${day.date} ${label} ${count}`}
            onClick={() => locate({ status, begin: day.date, end: day.date })}
          >
            {count}
          </Button>
        ) : (
          count
        ),
    })),
  ];
  return (
    <Card
      className="sm-app-home-card sm-home-card-span-4"
      title="近 7 天邮件投递"
      extra={
        <Flex gap="small" align="center">
          {trends.length > 0 &&
            results
              .filter((result) => result.status !== 'SUCCESS')
              .map(({ field, status, label }) => {
                const total = trends.reduce((sum, day) => sum + Number(day[field]), 0);
                const text = label + ' ' + total.toLocaleString('zh-CN');
                return locate ? (
                  <Button
                    key={field}
                    type="link"
                    size="small"
                    danger={status === 'FAILED' && total > 0}
                    onClick={() => locate({ status, begin: trends[0]!.date, end: today })}
                  >
                    {text}
                  </Button>
                ) : (
                  <span key={field}>{text}</span>
                );
              })}
          <Segmented size="small" options={['趋势图', '数据表']} value={view} onChange={setView} />
        </Flex>
      }
    >
      {view === '趋势图' ? (
        <SmChart
          option={option}
          ariaLabel="近七日按完成日期统计的 SMTP 已接受、最终失败和结果未知邮件任务数"
        />
      ) : (
        <Table<EmailTrend>
          size="small"
          rowKey="date"
          pagination={false}
          columns={columns}
          dataSource={[...trends].reverse()}
          scroll={{ x: 640 }}
        />
      )}
      <div className="sm-app-home-metric-caption">
        按完成日期统计邮件任务数，结果未知的邮件可能已被接收
      </div>
    </Card>
  );
}

const waitLabel = (seconds: number) =>
  seconds < 60
    ? seconds + ' 秒'
    : seconds < 3600
      ? Math.floor(seconds / 60) + ' 分钟'
      : Math.floor(seconds / 3600) + ' 小时 ' + Math.floor((seconds % 3600) / 60) + ' 分钟';

export default function MessageHome({ active }: { active: boolean }) {
  const administrator = useUserStore(selectIsAdministrator);
  const navigate = useMessageNavigation();
  const locateBroadcast = navigate('inbox_broadcast');
  const locateMail = navigate('email_record');
  const broadcastAccess = usePermissionAccess(inboxBroadcastAccess.prefix);
  const mailAccess = usePermissionAccess(administrator ? recordAccess.prefix : undefined);
  const showBroadcast = broadcastAccess.can(inboxBroadcastAccess.permissions.listPage);
  const showMail = administrator && mailAccess.can(recordAccess.permissions.listPage);
  const broadcast = useHomeQuery({
    queryKey: [...inboxAdminQueryKeys.lists(), 'overview'],
    queryFn: messageHomeApi.broadcast,
    enabled: active && showBroadcast,
  });
  const mail = useHomeQuery({
    queryKey: [...emailRecordQueryKeys.lists(), 'overview'],
    queryFn: messageHomeApi.email,
    enabled: active && showMail,
  });
  // 两项查询独立授权。权限拒绝时撤下对应的全部统计，包括下方的邮件趋势。
  const broadcastError = getBlockingQueryError(broadcast);
  const mailError = getBlockingQueryError(mail);
  const announcement = showBroadcast && !broadcastError ? broadcast.data : undefined;
  const queue = showMail && !mailError ? mail.data : undefined;
  const cardClass =
    'sm-app-home-card ' +
    (showBroadcast && showMail ? 'sm-home-card-span-2' : 'sm-home-card-span-4');

  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="message" />
      {broadcastAccess.error && (
        <RequestErrorState
          error={broadcastAccess.error}
          onRetry={() => void broadcastAccess.refetch()}
        />
      )}
      {administrator && mailAccess.error && (
        <RequestErrorState error={mailAccess.error} onRetry={() => void mailAccess.refetch()} />
      )}
      {(showBroadcast || showMail) && (
        <HomeCardGrid>
          {showBroadcast && (
            <Card
              className={cardClass}
              title={
                <HomeCardTitle
                  refreshing={broadcast.isFetching}
                  onRefresh={() => void broadcast.refetch()}
                  refreshLabel="刷新公告统计"
                >
                  全站公告
                </HomeCardTitle>
              }
              loading={broadcast.isPending}
            >
              {broadcastError && (
                <RequestErrorState
                  title="公告统计加载失败"
                  error={broadcastError}
                  onRetry={() => void broadcast.refetch()}
                />
              )}
              {announcement && (
                <>
                  <HomeMetrics
                    items={[
                      {
                        label: '待发布及发布中',
                        value: Number(announcement.pending),
                        onClick: recordLink(locateBroadcast, { status: 'PENDING,PUBLISHING' }),
                      },
                      {
                        label: '发布失败',
                        value: Number(announcement.failed),
                        status: 'error',
                        onClick: recordLink(locateBroadcast, { status: 'FAILED' }),
                      },
                      {
                        label: '今日已发布',
                        value: Number(announcement.published),
                        status: 'success',
                        onClick: recordLink(locateBroadcast, {
                          status: 'PUBLISHED',
                          publishDate: announcement.today,
                        }),
                      },
                    ]}
                  />
                  {broadcast.isRefetchError && (
                    <div className="sm-app-home-metric-caption">
                      上次更新 {formatBeijingInstant(new Date(broadcast.dataUpdatedAt))}
                    </div>
                  )}
                </>
              )}
            </Card>
          )}
          {showMail && (
            <Card
              className={cardClass}
              title={
                <HomeCardTitle
                  refreshing={mail.isFetching}
                  onRefresh={() => void mail.refetch()}
                  refreshLabel="刷新邮件队列和投递趋势"
                >
                  邮件队列
                </HomeCardTitle>
              }
              loading={mail.isPending}
              extra={queue && `最长等待 ${waitLabel(Number(queue.oldestWaitSeconds))}`}
            >
              {mailError && (
                <RequestErrorState
                  title="邮件统计加载失败"
                  error={mailError}
                  onRetry={() => void mail.refetch()}
                />
              )}
              {queue && (
                <>
                  <HomeMetrics
                    items={[
                      {
                        label: '待发送',
                        value: Number(queue.pending),
                        onClick: recordLink(locateMail, { status: 'PENDING' }),
                      },
                      {
                        label: '等待重试',
                        value: Number(queue.retryWait),
                        status: 'warning',
                        onClick: recordLink(locateMail, { status: 'RETRY_WAIT' }),
                      },
                    ]}
                  />
                  {mail.isRefetchError && (
                    <div className="sm-app-home-metric-caption">
                      上次更新 {formatBeijingInstant(new Date(mail.dataUpdatedAt))}
                    </div>
                  )}
                </>
              )}
            </Card>
          )}
          {queue && <MailTrend trends={queue.trends} today={queue.today} locate={locateMail} />}
        </HomeCardGrid>
      )}
    </div>
  );
}
