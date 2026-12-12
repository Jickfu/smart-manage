import { BeijingDatePicker as DatePicker } from '@/domain/common/component/BeijingDatePicker';
import { ListFilterField } from '@/domain/common/page/list/ListFilterFields';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import type { AuditLogTimeRange } from './types';

interface Props {
  label: string;
  value: AuditLogTimeRange;
  onChange: (range: AuditLogTimeRange) => void;
}

export default function AuditLogFilter({ label, value, onChange }: Props) {
  return (
    <ListFilterField label={label}>
      <DatePicker.RangePicker
        showTime
        value={value}
        onChange={(dates) => onChange(dates?.[0] && dates[1] ? [dates[0], dates[1]] : null)}
      />
    </ListFilterField>
  );
}

export function AuditLogTimeSummary({ label, value, onChange }: Props) {
  if (!value) return null;
  return (
    <ListFilterSummary
      items={[
        {
          key: 'timeRange',
          label: `${label}：${value[0].format('YYYY-MM-DD HH:mm:ss')} 至 ${value[1].format('YYYY-MM-DD HH:mm:ss')}`,
          onRemove: () => onChange(null),
        },
      ]}
    />
  );
}
