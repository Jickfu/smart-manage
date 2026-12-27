import { useMemo, useState } from 'react';
import { Button, Card, Empty, Progress, Segmented, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { EChartsCoreOption } from 'echarts/core';
import { chartCategoryColors, chartTaskStatusColors } from '@/domain/common/chart/chartColors';
import SmChart from '@/domain/common/chart/SmChart';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { invocationResultOptions } from '../invocation/invocationPresentation';
import type { InvocationOverview } from './api';

const count = (value: number | string) => Number(value).toLocaleString('zh-CN');

function Trend({ hours }: Pick<InvocationOverview, 'hours'>) {
  const [view, setView] = useState('趋势图');
  const option = useMemo<EChartsCoreOption>(
    () => ({
      tooltip: { trigger: 'axis', confine: true },
      legend: { bottom: 0 },
      grid: {
        left: 40,
        right: 22,
        top: 12,
        bottom: 48,
        outerBoundsMode: 'same',
        outerBoundsContain: 'axisLabel',
      },
      xAxis: {
        type: 'category',
        data: hours.map((hour) => hour.startTime),
        axisLabel: { formatter: (time: string) => time.slice(11, 16) },
      },
      yAxis: { type: 'value', minInterval: 1 },
      series: [
        {
          name: '调用量（次）',
          type: 'line',
          smooth: false,
          connectNulls: false,
          itemStyle: { color: chartCategoryColors[0] },
          data: hours.map((hour) => Number(hour.total)),
        },
        {
          name: '失败量（次）',
          type: 'line',
          smooth: false,
          connectNulls: false,
          lineStyle: { type: 'dashed' },
          symbol: 'diamond',
          itemStyle: { color: chartTaskStatusColors.failed },
          data: hours.map((hour) => Number(hour.failed)),
        },
      ],
    }),
    [hours],
  );
  return (
    <Card
      className="sm-app-home-card sm-home-card-span-2"
      title="近 24 小时调用趋势"
      extra={
        <Segmented size="small" options={['趋势图', '数据表']} value={view} onChange={setView} />
      }
    >
      {view === '趋势图' ? (
        <SmChart option={option} ariaLabel="近 24 小时按小时汇总的调用次数与失败次数" />
      ) : (
        <div className="sm-openapi-hourly">
          <table aria-label="近 24 小时全部分时统计">
            <thead>
              <tr>
                <th>每小时起点</th>
                <th>调用次数</th>
                <th>失败次数</th>
              </tr>
            </thead>
            <tbody>
              {hours.map((hour) => (
                <tr key={hour.startTime}>
                  <th scope="row">{hour.startTime}</th>
                  <td>{count(hour.total)}</td>
                  <td>{count(hour.failed)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  );
}

function Ranking({ data }: { data: InvocationOverview }) {
  const [view, setView] = useState('API');
  const items = view === 'API' ? data.operations : data.applications;
  // 未识别的请求也计入调用总量，不能用前五项合计作为占比的分母。
  const total = data.hours.reduce((sum, hour) => sum + Number(hour.total), 0);
  return (
    <Card
      className="sm-app-home-card sm-home-card-span-2"
      title="近 24 小时调用排行"
      extra={
        <Segmented size="small" options={['API', '第三方应用']} value={view} onChange={setView} />
      }
    >
      {items.length > 0 ? (
        <ol className="sm-openapi-ranking" aria-label={view + '调用量前五名'}>
          {items.map((entry, index) => (
            <li key={entry.key}>
              <span className="sm-openapi-place">{index + 1}</span>
              <div>
                <div className="sm-openapi-rank-values">
                  <span title={entry.key}>{entry.key}</span>
                  <strong>{count(entry.total)} 次</strong>
                </div>
                <Progress
                  percent={total ? (Number(entry.total) / total) * 100 : 0}
                  status="normal"
                  strokeColor={chartCategoryColors[0]}
                  showInfo={false}
                  size="small"
                  aria-label="占全部调用量"
                />
              </div>
            </li>
          ))}
        </ol>
      ) : (
        <Empty
          className="sm-openapi-ranking-empty"
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={view === 'API' ? '暂无可排名的 API' : '暂无可排名的第三方应用'}
        />
      )}
    </Card>
  );
}

export default function InvocationCards({ data }: { data: InvocationOverview }) {
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const columns: ColumnsType<InvocationOverview['failures'][number]> = [
    {
      title: '请求时间',
      dataIndex: 'requestTime',
      width: 188,
      render: (time: string, record) => (
        <Button
          type="link"
          size="small"
          onClick={() =>
            openBillTab(
              'openapi',
              componentKeys.openApiInvocationDetail,
              record.id,
              OperationType.VIEW,
              { requestTime: record.requestTime },
            )
          }
        >
          {time}
        </Button>
      ),
    },
    {
      title: '操作标识',
      dataIndex: 'operationKey',
      ellipsis: true,
      render: (value?: string) => value || '—',
    },
    {
      title: '第三方应用编码',
      dataIndex: 'applicationNumber',
      ellipsis: true,
      render: (value?: string) => value || '—',
    },
    {
      title: '结果',
      dataIndex: 'resultType',
      width: 112,
      render: (value: string) => (
        <Tag color={value === 'BUSINESS_FAILED' ? 'warning' : 'error'}>
          {invocationResultOptions.find((entry) => entry.value === value)?.label ?? value}
        </Tag>
      ),
    },
  ];
  return (
    <HomeCardGrid>
      <Trend hours={data.hours} />
      <Ranking data={data} />
      <Card
        className="sm-app-home-card sm-home-card-span-4"
        title="最近失败调用"
        extra="近 24 小时"
      >
        <Table
          rowKey="id"
          size="small"
          columns={columns}
          pagination={false}
          dataSource={data.failures}
          locale={{ emptyText: '近 24 小时无失败调用' }}
        />
      </Card>
    </HomeCardGrid>
  );
}
