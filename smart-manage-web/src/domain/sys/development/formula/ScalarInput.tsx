import { Input, Select } from 'antd';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import {
  getDatePickerValueProps,
  getDateTimePickerValueProps,
  normalizeDatePickerValue,
} from '@/domain/common/page/edit/dateFormValue';

interface Props {
  type: string;
  disabled?: boolean;
  value?: string | boolean | null;
  maxLength?: number | null;
  placeholder?: string;
  onChange: (value?: string | boolean) => void;
}
/** 固定值与试算输入共用日期、布尔和无损数值控件。 */
export default function ScalarInput({
  type,
  value,
  maxLength,
  disabled,
  placeholder,
  onChange,
}: Props) {
  const text = typeof value === 'string' ? value : undefined;
  if (type === 'DATE')
    return (
      <BeijingDatePicker
        disabled={disabled}
        {...getDatePickerValueProps(text)}
        onChange={(date) => onChange(normalizeDatePickerValue(date))}
      />
    );
  if (type === 'DATETIME')
    return (
      <BeijingDatePicker
        disabled={disabled}
        showTime
        {...getDateTimePickerValueProps(text?.replace('T', ' '))}
        onChange={(date) => onChange(date?.format('YYYY-MM-DDTHH:mm:ss'))}
      />
    );
  if (type === 'BOOLEAN')
    return (
      <Select
        disabled={disabled}
        allowClear
        placeholder="选择布尔值"
        value={typeof value === 'boolean' ? String(value) : undefined}
        options={[
          { label: '是', value: 'true' },
          { label: '否', value: 'false' },
        ]}
        onChange={(choice) => onChange(typeof choice === 'string' ? choice === 'true' : undefined)}
      />
    );
  return (
    <Input
      disabled={disabled}
      allowClear
      value={text ?? ''}
      maxLength={maxLength ?? 4000}
      placeholder={
        type === 'DECIMAL'
          ? '输入十进制数'
          : type === 'INTEGER'
            ? '输入整数'
            : (placeholder ?? '输入固定值')
      }
      onChange={(event) => {
        const next = event.target.value;
        // 文本可显式传空串，数值清空时应恢复未填写状态。
        onChange(next === '' && (type === 'INTEGER' || type === 'DECIMAL') ? undefined : next);
      }}
    />
  );
}
