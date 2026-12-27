import { Button, Card } from 'antd';
import type { UseQueryResult } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import HomeCardTitle from './HomeCardTitle';
import HomeMetrics, { type HomeMetric } from './HomeMetrics';
import './HomeCountCard.css';

interface CountItem {
  label: string;
  status?: HomeMetric['status'];
  query: UseQueryResult<number>;
}

/** 各指标沿用各自列表的查询与权限，单项失败时其他结果仍可查看。 */
function countValue(query: UseQueryResult<number>) {
  const error = getBlockingQueryError(query);
  if (error) {
    return (
      <div className="sm-home-count-error" role="alert">
        加载失败
        <RequestErrorDescription error={error} />
        <Button type="primary" onClick={() => void query.refetch()}>
          重试
        </Button>
      </div>
    );
  }
  return query.data ?? <span>加载中…</span>;
}

interface HomeCountCardProps {
  title: string;
  items: CountItem[];
  span?: 2 | 4;
}

export default function HomeCountCard({ title, items, span = 4 }: HomeCountCardProps) {
  const visible = items.filter((item) => item.query.isEnabled);
  if (!visible.length) return null;
  return (
    <Card
      className={`sm-app-home-card sm-home-card-span-${span}`}
      title={
        <HomeCardTitle
          refreshing={visible.some(({ query }) => query.isFetching)}
          onRefresh={() => visible.forEach(({ query }) => void query.refetch())}
        >
          {title}
        </HomeCardTitle>
      }
    >
      <HomeMetrics
        items={visible.map(({ label, status, query }) => ({
          label,
          status,
          value: countValue(query),
        }))}
      />
    </Card>
  );
}
