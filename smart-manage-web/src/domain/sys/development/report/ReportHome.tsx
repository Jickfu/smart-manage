import { Button, Card, Empty, Spin } from 'antd';
import { isResourceUnavailable } from '@/api/queryErrorFeedback';
import {
  RequestErrorDescription,
  RequestErrorState,
} from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { openPublishedReport } from '@/services/navigationService';
import { retainedPageLimitMessage } from '@/stores/workbench';
import { reportApi } from './api';
import ReportChart from './ReportChart';
import { displayTotal, totalLabel } from './reportDisplay';
import type { HomeCard } from './types';
import { useReport, useReportScope } from './useReport';

function ReportCard({ card, first }: { card: HomeCard; first: boolean }) {
  const feedback = useOperationFeedback();
  const { data, denied, error, refreshing, refresh } = useReport(
    { reportKey: card.reportKey },
    true,
  );
  const count = card.kind === 'COUNT';
  if (denied) return null;
  async function open() {
    if (!data) return;
    const result = await openPublishedReport(card.reportKey, {
      startDate: data.startDate,
      endDate: data.endDate,
    });
    if (result.status === 'failed') feedback.fromError(result.error, '打开报表失败');
    if (result.status === 'capacity-exceeded') feedback.warning(retainedPageLimitMessage());
  }
  return (
    <Card
      className={'sm-app-home-card sm-home-card-span-' + card.span}
      title={
        <HomeCardTitle refreshing={refreshing} onRefresh={first ? refresh : undefined}>
          {card.title}
        </HomeCardTitle>
      }
      extra={
        data &&
        card.kind === 'CHART' && (
          <Button type="link" size="small" onClick={() => void open()}>
            查看报表
          </Button>
        )
      }
    >
      {error ? (
        <div role="alert">
          <RequestErrorDescription error={error} />
          {first && (
            <Button type="link" onClick={refresh}>
              重试
            </Button>
          )}
        </div>
      ) : !data ? (
        <Spin />
      ) : data.summary.count === 0 ? (
        <Empty description="当前范围暂无单据" />
      ) : (
        <>
          {card.kind === 'CHART' ? (
            <ReportChart definition={data.definition} groups={data.summary.groups} />
          ) : (
            <HomeMetrics
              items={[
                {
                  label: count ? (data.table ? '明细行数' : '单据数') : totalLabel(data.definition),
                  value: count ? data.summary.count : displayTotal(data.summary.total),
                  status: count ? 'processing' : undefined,
                  onClick: () => void open(),
                },
              ]}
            />
          )}
          <div className="sm-app-home-metric-caption">
            {data.startDate} 至 {data.endDate}
          </div>
        </>
      )}
    </Card>
  );
}

export default function ReportHome({
  application,
  active,
}: {
  application: string;
  active: boolean;
}) {
  const scope = useReportScope();
  const query = useHomeQuery({
    queryKey: [...scope, 'home', application],
    queryFn: ({ signal }) => reportApi.home(application, signal),
    enabled: active,
    staleTime: 0,
    gcTime: 0,
    retry: false,
  });
  if (!active) return null;
  if (query.isFetching || query.isPending) return <Spin />;
  if (query.error && !isResourceUnavailable(query.error))
    return <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />;
  if (query.error || !query.data?.cards.length)
    return (
      <Card className="sm-app-home-card">
        <Empty description="暂无首页内容" />
      </Card>
    );
  // 后端已按当前账号过滤布局。同一报表的不同呈现共享查询键，刷新入口只放在首张卡片。
  const cards = query.data.cards;
  return (
    <HomeCardGrid>
      {cards.map((card, index) => (
        <ReportCard
          key={card.reportKey + ':' + index}
          card={card}
          first={cards.findIndex((item) => item.reportKey === card.reportKey) === index}
        />
      ))}
    </HomeCardGrid>
  );
}
