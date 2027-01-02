import { describe, expect, it, vi } from 'vitest';
import dayjs from 'dayjs';
import {
  DATE_TIME_FORMAT,
  beijingNow,
  formatBeijingInstant,
  normalizeDateTimeText,
} from '../../component/beijingTime';
import {
  getDatePickerValueProps,
  getDateTimePickerValueProps,
  normalizeDatePickerValue,
  normalizeDateTimePickerValue,
} from './dateFormValue';

describe('dateFormValue', () => {
  it('兼容无偏移对象值，保留小数秒，并拒绝不存在的日期和带偏移量的时间', () => {
    expect(normalizeDateTimeText('2030-05-01T09:00')).toBe('2030-05-01 09:00:00');
    expect(normalizeDateTimeText('2030-05-01 09:00:00.010200')).toBe('2030-05-01 09:00:00.0102');
    expect(normalizeDateTimeText('2030-05-01T09:00:00.000000001')).toBe(
      '2030-05-01 09:00:00.000000001',
    );
    expect(normalizeDateTimeText('2030-05-01T09:00:00Z')).toBeUndefined();
    expect(normalizeDateTimeText('2030-02-29 15:03:57')).toBeUndefined();
    expect(
      normalizeDateTimePickerValue(getDateTimePickerValueProps('2030-05-01T09:00').value),
    ).toBe('2030-05-01 09:00:00');
  });
  it('将后端日期字符串转换为 DatePicker 值', () => {
    expect(getDatePickerValueProps('2026-07-28').value?.format('YYYY-MM-DD')).toBe('2026-07-28');
    expect(getDatePickerValueProps('').value).toBeUndefined();
  });

  it('北京时间跨日取今天，且浏览器夏令时不改写表单钟表时间', () => {
    vi.useFakeTimers();
    try {
      expect(formatBeijingInstant(new Date('2026-01-31T16:05:00Z'))).toBe('2026-02-01 00:05:00');
      vi.setSystemTime(new Date('2026-12-31T16:30:00Z'));
      expect(beijingNow().format(DATE_TIME_FORMAT)).toBe('2027-01-01 00:30:00');
      const { value } = getDateTimePickerValueProps('2026-03-08 02:30:00');
      expect(normalizeDateTimePickerValue(value)).toBe('2026-03-08 02:30:00');
    } finally {
      vi.useRealTimers();
    }
  });

  it('将 DatePicker 值转换为后端日期字符串', () => {
    expect(normalizeDatePickerValue(dayjs('2026-07-29'))).toBe('2026-07-29');
    expect(normalizeDatePickerValue(null)).toBeUndefined();
  });
});
