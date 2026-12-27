import { useMemo, useState } from 'react';
import { Card, Segmented, Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import type { EChartsCoreOption } from 'echarts/core';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { formatBeijingInstant } from '@/domain/common/component/beijingTime';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import SmChart from '@/domain/common/chart/SmChart';
import { chartTaskStatusColors } from '@/domain/common/chart/chartColors';
import { jobAccess } from '../job/permissions';
import { jobQueryKeys } from '../job/queryKeys';
import { schedulerHomeApi } from './api';
import type { SchedulerTrend } from './types';

const trendColumns: ColumnsType<SchedulerTrend> = [
  { title: '日期', dataIndex: 'date', ellipsis: true, width: 160 },
  // 次数是核对数据，不省略或缩写原值。
  { title: '成功（次）', dataIndex: 'success', ellipsis: false, align: 'right' },
  // 次数是核对数据，不省略或缩写原值。
  { title: '失败（次）', dataIndex: 'failed', ellipsis: false, align: 'right' },
  // 次数是核对数据，不省略或缩写原值。
  { title: '已跳过（次）', dataIndex: 'skipped', ellipsis: false, align: 'right' },
];

function ExecutionTrend({ trends }: { trends: SchedulerTrend[] }) {
  const [view, setView] = useState('趋势图');
  const option = useMemo<EChartsCoreOption>(
    () => ({
      tooltip: { trigger: 'axis' },
      legend: { bottom: 0 },
      grid: {
        left: 42,
        right: 18,
        top: 18,
        bottom: 42,
        outerBoundsMode: 'same',
        outerBoundsContain: 'axisLabel',
      },
      xAxis: { type: 'category', data: trends.map((item) => item.date.slice(5)) },
      yAxis: { type: 'value', minInterval: 1 },
      series: [
        {
          name: '成功',
          itemStyle: { color: chartTaskStatusColors.success },
          type: 'bar',
          data: trends.map((item) => item.success),
        },
        {
          name: '失败',
          itemStyle: { color: chartTaskStatusColors.failed },
          type: 'bar',
          data: trends.map((item) => item.failed),
        },
        {
          name: '已跳过',
          itemStyle: { color: chartTaskStatusColors.skipped },
          type: 'bar',
          data: trends.map((item) => item.skipped),
        },
      ],
    }),
    [trends],
  );
  return (
    <Card
      className="sm-app-home-card sm-home-card-span-4"
      title="近 7 天执行结果"
      extra={
        <Segmented size="small" options={['趋势图', '数据表']} value={view} onChange={setView} />
      }
    >
      {view === '趋势图' ? (
        <SmChart option={option} ariaLabel="近七天任务执行趋势" />
      ) : (
        <Table<SchedulerTrend>
          size="small"
          rowKey="date"
          pagination={false}
          columns={trendColumns}
          dataSource={trends}
          scroll={{ x: 640 }}
        />
      )}
      <div className="sm-app-home-metric-caption">
        按开始日期统计，执行中和结果未知的记录不计入趋势
      </div>
    </Card>
  );
}

export default function SchedulerHome({ active }: { active: boolean }) {
  const access = usePermissionAccess(jobAccess.prefix);
  // 执行记录和常驻任务有独立的列表权限，不能据此读取定时任务统计。
  const allowed = !access.loading && access.can(jobAccess.permissions.list);
  const query = useHomeQuery({
    queryKey: jobQueryKeys.summary(),
    queryFn: schedulerHomeApi.summary,
    enabled: active && allowed,
  });
  const error = getBlockingQueryError(query);
  const summary = query.data;
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="scheduler" />
      {access.error && (
        <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
      )}
      {allowed &&
        (error ? (
          <Card className="sm-app-home-card">
            <RequestErrorState
              title="调度统计加载失败"
              error={error}
              onRetry={() => void query.refetch()}
            />
          </Card>
        ) : (
          <HomeCardGrid>
            <Card
              className="sm-app-home-card sm-home-card-span-2"
              title={
                <HomeCardTitle
                  refreshing={query.isFetching}
                  onRefresh={() => void query.refetch()}
                  refreshLabel="刷新任务统计和执行趋势"
                >
                  定时任务
                </HomeCardTitle>
              }
              extra={summary && `共 ${summary.totalJobs.toLocaleString('zh-CN')} 个`}
              loading={!summary}
            >
              {summary && (
                <HomeMetrics
                  items={[
                    { label: '已启用', value: summary.enabledJobs, status: 'success' },
                    { label: '已暂停', value: summary.pausedJobs },
                  ]}
                />
              )}
            </Card>
            <Card
              className="sm-app-home-card sm-home-card-span-2"
              title="执行概况"
              extra={
                query.isRefetchError &&
                `上次更新 ${formatBeijingInstant(new Date(query.dataUpdatedAt))}`
              }
              loading={!summary}
            >
              {summary && (
                <HomeMetrics
                  items={[
                    { label: '今日开始', value: summary.todayExecutions },
                    { label: '今日失败', value: summary.todayFailedExecutions, status: 'error' },
                    { label: '正在执行', value: summary.runningExecutions, status: 'processing' },
                  ]}
                />
              )}
            </Card>
            {summary && <ExecutionTrend trends={summary.trends} />}
          </HomeCardGrid>
        ))}
    </div>
  );
}
