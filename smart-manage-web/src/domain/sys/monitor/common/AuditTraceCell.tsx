import { Button, Typography } from 'antd';

export function AuditTraceCell({
  traceId,
  onLocate,
}: {
  traceId?: string;
  onLocate: (value: string) => void;
}) {
  if (!traceId) return '-';
  // 单元格保留首尾便于辨认，筛选与复制始终使用完整标识。
  const label = traceId.length > 18 ? `${traceId.slice(0, 9)}…${traceId.slice(-8)}` : traceId;
  return (
    <Typography.Text copyable={{ text: traceId, tooltips: ['复制 Trace ID', '已复制'] }}>
      <Button
        type="link"
        size="small"
        title={`精确筛选 Trace ID ${traceId}`}
        onClick={() => onLocate(traceId)}
      >
        {label}
      </Button>
    </Typography.Text>
  );
}
