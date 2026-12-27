import { Button } from 'antd';
import type { ReactNode } from 'react';
import './HomeMetrics.css';

export interface HomeMetric {
  label: string;
  value: ReactNode;
  status?: 'success' | 'error' | 'warning' | 'processing';
  onClick?: () => void;
}

// 长数字按本格可用宽度缩小，保留所有位数，不改变同一行的布局。
function metricLength(text: string) {
  if (text.length > 9) return 'long';
  if (text.length > 6) return 'medium';
  if (text.length > 3) return 'short';
}

function metricValue({ value, status }: HomeMetric) {
  if (typeof value !== 'number' && typeof value !== 'string') return value;
  const text = value.toLocaleString('zh-CN');
  return (
    <strong
      className="sm-app-home-metric-value"
      data-length={metricLength(text)}
      data-status={value === 0 || value === '0' ? undefined : status}
    >
      {text}
    </strong>
  );
}

export default function HomeMetrics({ items }: { items: HomeMetric[] }) {
  return (
    <div className="sm-home-metrics">
      {items.map((item) => {
        const value = metricValue(item);
        const label = <span className="sm-home-metric-label">{item.label}</span>;
        return (
          <div key={item.label} className="sm-home-metric">
            {item.onClick ? (
              <Button type="link" className="sm-home-metric-link" onClick={item.onClick}>
                {value}
                {label}
              </Button>
            ) : (
              <>
                {value}
                {label}
              </>
            )}
          </div>
        );
      })}
    </div>
  );
}
