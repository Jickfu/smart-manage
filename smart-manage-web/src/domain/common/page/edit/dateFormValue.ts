import type { Dayjs } from 'dayjs';

import {
  DATE_FORMAT,
  DATE_TIME_FORMAT,
  parseBeijingTime,
  normalizeDateTimeText,
} from '../../component/beijingTime';

/** 后端日期字符串转换为 Ant Design DatePicker 使用的 Dayjs 值。 */
export function getDatePickerValueProps(value?: unknown): { value?: Dayjs } {
  return { value: value ? parseBeijingTime(String(value), DATE_FORMAT) : undefined };
}

/** DatePicker 值统一转换为后端接口约定的日期字符串。 */
export function normalizeDatePickerValue(value?: Dayjs | null): string | undefined {
  return value?.format(DATE_FORMAT);
}

/** 后端日期时间字符串转换为 Ant Design DatePicker 使用的 Dayjs 值。 */
export function getDateTimePickerValueProps(value?: unknown): { value?: Dayjs } {
  return {
    value: value
      ? parseBeijingTime(normalizeDateTimeText(String(value)) ?? String(value))
      : undefined,
  };
}

/** DatePicker 日期时间值统一转换为后端约定格式。 */
export function normalizeDateTimePickerValue(value?: Dayjs | null): string | undefined {
  return value?.format(DATE_TIME_FORMAT);
}

/** 让单据、规则和审批条件使用同一组日期控件与数据转换。 */
export function datePickerBinding(showTime: boolean) {
  return {
    getValueProps: showTime ? getDateTimePickerValueProps : getDatePickerValueProps,
    normalize: showTime ? normalizeDateTimePickerValue : normalizeDatePickerValue,
    showTime,
  };
}
