import { useState } from 'react';
import { Button, Card, Empty, Flex, Select, Spin, Table, Typography, Input } from 'antd';
import ReportLines from './ReportLines';
import ReportFilters from './ReportFilters';
import { ReportOutputActions } from '../billPrint/ReportOutputActions';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { DATE_FORMAT, parseBeijingTime } from '@/domain/common/component/beijingTime';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import type { PageComponentProps } from '@/domain/common/page/types';
import { billStatusOptions } from '../billRuntime/listModel';
import ReportChart from './ReportChart';
import ReportDetails from './ReportDetails';
import { displayTotal, reportGroupName, statusName, totalLabel } from './reportDisplay';
import type { ReportFilter, ReportGroup, ReportStatus } from './types';
import { useReport, useReportScope } from './useReport';
import './report.css';

export default function ReportPage({ componentKey, active, context }: PageComponentProps) {
  const scope = useReportScope();
  const reportKey = componentKey.replaceAll('/', '.');
  return (
    <ReportContent
      key={JSON.stringify([...scope, reportKey, context?.revision])}
      initial={
        context?.revision && context.startDate && context.endDate
          ? { startDate: context.startDate, endDate: context.endDate }
          : {}
      }
      reportKey={reportKey}
      active={active}
    />
  );
}

function ReportContent({
  reportKey,
  active,
  initial,
}: {
  reportKey: string;
  active: boolean;
  initial: ReportFilter;
}) {
  const feedback = useOperationFeedback();
  const [filter, setFilter] = useState<ReportFilter>(initial);
  const [group, setGroup] = useState<{ key: string; version: number }>();
  const { data, error, refreshing, refresh, denied, recheck, canPrint, canExport } = useReport(
    { reportKey, ...filter },
    active,
  );
  const definition = data?.definition;
  const summary = data?.summary;
  const start = filter.startDate ?? data?.startDate;
  const end = filter.endDate ?? data?.endDate;
  function change(next: ReportFilter) {
    setFilter(next);
    setGroup(undefined);
  }
  if (!active) return null;
  if (denied) return <RequestErrorState error={error} onRetry={refresh} />;
  return (
    <div className="sm-report-page">
      <Card size="small">
        <Flex align="center" wrap gap="middle">
          <label>业务日期</label>
          <BeijingDatePicker.RangePicker
            value={
              start && end
                ? [parseBeijingTime(start, DATE_FORMAT), parseBeijingTime(end, DATE_FORMAT)]
                : null
            }
            format={DATE_FORMAT}
            allowClear={false}
            disabled={refreshing}
            onChange={(dates, values) => {
              if (!dates?.[0] || !dates[1]) return;
              if (!dates[1].isBefore(dates[0].add(10, 'year'))) {
                feedback.warning('业务日期范围不能超过十年');
                return;
              }
              change({ ...filter, startDate: values[0], endDate: values[1] });
            }}
          />
          <label>单据状态</label>
          <Select<ReportStatus>
            aria-label="单据状态"
            className="sm-report-status"
            allowClear
            placeholder="全部可用状态"
            disabled={refreshing || !summary}
            value={filter.status}
            options={billStatusOptions(summary?.workflow).filter(
              ({ value }) =>
                !definition?.statuses.length || definition.statuses.includes(value as ReportStatus),
            )}
            onChange={(status) => change({ ...filter, status })}
          />
          {data?.table && (
            <Input.Search
              key={filter.keyword ?? ''}
              aria-label="搜索明细"
              maxLength={120}
              className="sm-report-keyword"
              defaultValue={filter.keyword}
              allowClear
              placeholder="单号或输出列内容"
              onSearch={(keyword) => change({ ...filter, keyword: keyword.trim() || undefined })}
            />
          )}
          {definition?.lines?.mode === 'PROGRESS' && (
            <Select
              aria-label="行进度"
              className="sm-report-status"
              allowClear
              placeholder="全部进度"
              value={filter.progress}
              options={[
                { value: 'OPEN', label: '待执行' },
                { value: 'DONE', label: '已完成' },
              ]}
              onChange={(progress) => change({ ...filter, progress })}
            />
          )}
          <Button disabled={refreshing} onClick={() => change({})}>
            恢复默认
          </Button>
          <Button type="primary" loading={refreshing} onClick={refresh}>
            刷新
          </Button>
          {data && (
            <ReportOutputActions
              canPrint={canPrint}
              canExport={canExport}
              target={{
                key: reportKey,
                version: data.version,
                purpose: 'REPORT',
                report: {
                  version: data.version,
                  query: { reportKey, ...filter, startDate: data.startDate, endDate: data.endDate },
                },
              }}
            />
          )}
          {data?.table && <ReportFilters result={data} filter={filter} change={change} />}
          {!!definition?.statuses.length && (
            <Typography.Text type="secondary">
              限定状态　{definition.statuses.map(statusName).join('、')}
            </Typography.Text>
          )}
        </Flex>
      </Card>
      {error ? (
        <RequestErrorState error={error} onRetry={refresh} />
      ) : !data || !definition || !summary ? (
        <Spin />
      ) : (
        <>
          <Card size="small">
            {summary.count === 0 ? (
              <Empty description="当前范围暂无单据" />
            ) : (
              <HomeMetrics
                items={[
                  {
                    label: data.table ? '明细行数' : '单据数',
                    value: summary.count,
                    status: 'processing',
                  },
                  ...(definition.fieldId
                    ? [{ label: totalLabel(definition), value: displayTotal(summary.total) }]
                    : []),
                ]}
              />
            )}
          </Card>
          {summary.count > 0 && (
            <div className="sm-report-groups">
              <Card size="small">
                <ReportChart definition={definition} groups={summary.groups} />
              </Card>
              <Card size="small">
                <Table<ReportGroup>
                  rowKey="key"
                  dataSource={summary.groups}
                  size="small"
                  pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
                  columns={[
                    {
                      title: definition.grouping === 'STATUS' ? '单据状态' : '业务月份',
                      dataIndex: 'key',
                      render: (key: string) => (
                        <Button
                          size="small"
                          type="link"
                          onClick={() => setGroup({ key, version: data.version })}
                        >
                          {reportGroupName(definition, key)}
                        </Button>
                      ),
                    },
                    {
                      title: data.table ? '明细行数' : '单据数',
                      dataIndex: 'count',
                      align: 'right',
                    },
                    {
                      title: totalLabel(definition),
                      dataIndex: 'total',
                      align: 'right',
                      ellipsis: true,
                      hidden: !definition.fieldId,
                      render: displayTotal,
                    },
                  ]}
                />
              </Card>
            </div>
          )}
          {data.table && (
            <ReportLines
              result={data}
              key={data.version}
              group={group?.version === data.version ? group.key : undefined}
              clear={() => setGroup(undefined)}
            />
          )}
          {!data.table &&
            group &&
            group.version === data.version &&
            summary.groups.some((item) => item.key === group.key) && (
              <ReportDetails
                result={data}
                status={filter.status}
                groupKey={group.key}
                onClose={() => setGroup(undefined)}
                onStale={() => {
                  setGroup(undefined);
                  feedback.warning('报表版本或访问权限已变化，正在重新核对汇总');
                  recheck();
                }}
              />
            )}
        </>
      )}
    </div>
  );
}
