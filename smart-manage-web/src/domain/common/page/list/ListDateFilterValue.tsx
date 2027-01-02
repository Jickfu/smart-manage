import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import {
  DATE_FORMAT,
  DATE_TIME_FORMAT,
  normalizeDateTimeText,
  parseBeijingTime,
} from '@/domain/common/component/beijingTime';

interface Props {
  range: boolean;
  showTime: boolean;
  values: string[];
  onChange: (values: string[]) => void;
}

/** 表头、展开条件和方案查询使用相同的北京时间输入，范围结束值由服务端换算为开区间。 */
export default function ListDateFilterValue({ range, showTime, values, onChange }: Props) {
  const format = showTime ? DATE_TIME_FORMAT : DATE_FORMAT;
  const parse = (text: string, last = false) => {
    if (!showTime) return parseBeijingTime(text, DATE_FORMAT);
    // 存量查询可以仅指定自然日。用于时间区间时，结束日包括当天最后一秒。
    const normalized = normalizeDateTimeText(text);
    if (normalized) return parseBeijingTime(normalized);
    const date = parseBeijingTime(text, DATE_FORMAT);
    return last ? date.endOf('day').startOf('second') : date;
  };
  if (range)
    return (
      <BeijingDatePicker.RangePicker
        className={showTime ? 'sm-list-datetime-range' : undefined}
        showTime={showTime}
        format={format}
        value={values.length === 2 ? [parse(values[0]!), parse(values[1]!, true)] : null}
        onChange={(dates) =>
          onChange(dates?.[0] && dates[1] ? [dates[0].format(format), dates[1].format(format)] : [])
        }
      />
    );
  return (
    <BeijingDatePicker
      showTime={showTime}
      format={showTime && values[0]?.length === 10 ? DATE_FORMAT : format}
      value={values[0] ? parse(values[0]) : null}
      onChange={(date) => onChange(date ? [date.format(format)] : [])}
    />
  );
}
