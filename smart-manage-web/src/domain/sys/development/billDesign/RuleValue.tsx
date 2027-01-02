import { Input, Select } from 'antd';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { datePickerBinding } from '@/domain/common/page/edit/dateFormValue';
import { isEnum, isMultiple, isReference } from '../billRuntime/billValues';
import type { BillField } from '../billRuntime/types';

type Value = string | boolean | string[] | null;
export function RuleValue({
  field,
  value,
  onChange,
  single = false,
}: {
  field: BillField;
  value?: Value;
  onChange: (value: Value) => void;
  single?: boolean;
}) {
  if (field.type === 'BOOLEAN')
    return (
      <Select
        allowClear
        aria-label="布尔值"
        value={value == null ? undefined : String(value)}
        options={[
          { label: '是', value: 'true' },
          { label: '否', value: 'false' },
        ]}
        onChange={(next) => onChange(next == null ? null : next === 'true')}
      />
    );
  if (field.type === 'DATE' || field.type === 'DATETIME') {
    const picker = datePickerBinding(field.type === 'DATETIME');
    return (
      <BeijingDatePicker
        showTime={picker.showTime}
        {...picker.getValueProps(typeof value === 'string' ? value : null)}
        onChange={(date) => onChange(picker.normalize(date) ?? null)}
      />
    );
  }
  const multiple = isMultiple(field) && !single;
  if (isEnum(field) || multiple)
    return (
      <Select
        allowClear
        aria-label="选项值"
        showSearch={isEnum(field) ? { optionFilterProp: ['label', 'value'] } : true}
        popupMatchSelectWidth={280}
        mode={multiple ? (isEnum(field) ? 'multiple' : 'tags') : undefined}
        tokenSeparators={multiple ? [',', '，'] : undefined}
        placeholder={isEnum(field) ? '选择枚举值' : '输入资料 ID 后回车'}
        value={value ?? undefined}
        options={field.options
          ?.filter((item) => !!item.value)
          .map((item) => ({
            value: item.value,
            label: (item.label || item.value) + (item.disabled ? '（已停用）' : ''),
            disabled: !!item.disabled,
          }))}
        optionRender={({ label, value }) => (isEnum(field) ? label + ' · ' + value : label)}
        onChange={(next) => onChange(next ?? null)}
      />
    );
  return (
    <Input
      aria-label="固定值"
      value={String(value ?? '')}
      placeholder={isReference(field) ? '资料 ID' : '固定值'}
      onChange={(event) => onChange(event.target.value || null)}
    />
  );
}
